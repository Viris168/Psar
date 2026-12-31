package com.psar.ai;

import com.psar.ai.service.action.Proposals;
import com.psar.ai.service.action.PurchaseActions;
import com.psar.ai.service.tool.Actor;
import com.psar.audit.service.AuditService;
import com.psar.common.exception.ForbiddenException;
import com.psar.common.exception.NotFoundException;
import com.psar.support.CatalogFixtures;
import com.psar.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.doThrow;

/** Uses a disposable store because independent transactions must see the same committed proposal. */
@TestPropertySource(properties={"app.ai.enabled=true","app.ai.provider=ollama","app.ai.chat-model=fixture",
        "app.ai.embedding-model=fixture","app.ai.memory.personal-enabled=false","app.ai.memory.redis-enabled=false"})
class M4PurchaseRaceIT extends IntegrationTest {
    @Autowired CatalogFixtures catalog;
    @Autowired JdbcTemplate jdbc;
    @Autowired PurchaseActions purchases;
    @Autowired Actor.Resolver actors;
    @MockitoSpyBean AuditService audit;

    private UUID propose(Actor actor, UUID supplier, UUID product) {
        UUID chat = jdbc.queryForObject("insert into chat_conversations(user_id) values (?) returning id",
                UUID.class, actor.userId());
        var key = new Actor.Turn(actor.userId(), chat, UUID.randomUUID());
        jdbc.update("""
                insert into chat_messages(conversation_id,client_message_id,role,actor_role,language,status,tool_name)
                values (?,?,'ASSISTANT','MANAGER','km','COMPLETED','PURCHASE_PROPOSAL')
                """, chat, key.clientMessageId());
        return purchases.propose(key, new Proposals.Draft(supplier, List.of(new Proposals.Line(product,5)))).actionId();
    }

    @Test
    void foreignDecisionsAndExpiry_leaveInventoryAndOrdersUntouched() {
        var owner = actors.requireActive(catalog.manager().getId());
        var other = actors.requireActive(catalog.manager().getId());
        var product = catalog.product(catalog.category("Expiry"), "Rice", "4.00", 17, 2);
        var supplier = catalog.supplier("Expiry-" + UUID.randomUUID()).getPublicId();
        var costs = List.of(new Proposals.Decisions.Cost(product.getPublicId(), new BigDecimal("2.50")));
        var before = counts();
        var id = propose(owner, supplier, product.getPublicId());
        assertThat(purchases.waiting(owner.userId())).singleElement()
                .satisfies(review -> assertThat(review.proposal().actionId()).isEqualTo(id));
        assertThat(purchases.waiting(other.userId())).isEmpty();
        assertThatThrownBy(() -> purchases.confirm(other, id, costs)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> purchases.reject(other, id)).isInstanceOf(NotFoundException.class);
        assertThat(jdbc.queryForObject("""
                select expires_at-created_at=interval '15 minutes' from ai_pending_actions where id=?
                """, Boolean.class, id)).isTrue();
        clock.advance(Duration.ofMinutes(15));
        assertThat(purchases.waiting(owner.userId())).isEmpty();
        assertThat(purchases.confirm(owner, id, costs).status()).isEqualTo(Proposals.Status.EXPIRED);
        assertThat(purchases.reject(owner, id).status()).isEqualTo(Proposals.Status.EXPIRED);
        assertThat(jdbc.queryForObject("select status from ai_pending_actions where id=? and po_no is null",
                String.class, id)).isEqualTo("EXPIRED");
        assertThat(counts()).isEqualTo(before);
        assertThat(catalog.quantityOf(product)).isEqualTo(17);
    }

    private record Counts(long orders, long items, long audits, long movements) {
        Counts afterOnePurchase() {
            return new Counts(orders + 1, items + 1, audits + 2, movements);
        }
    }

    private Counts counts() {
        return jdbc.queryForObject("""
                select (select count(*) from purchase_orders) as orders,
                       (select count(*) from purchase_order_items) as items,
                       (select count(*) from audit_logs where entity='PURCHASE_ORDER') as audits,
                       (select count(*) from stock_movements) as movements
                """, (rs, i) -> new Counts(rs.getLong("orders"), rs.getLong("items"),
                rs.getLong("audits"), rs.getLong("movements")));
    }

    @Test
    void executionAuditFailure_rollsBackFlushedOrderAndStandardAudit_thenRetrySucceedsOnce() {
        var owner = actors.requireActive(catalog.manager().getId());
        var product = catalog.product(catalog.category("Rollback"), "Rice", "4.00", 17, 2);
        var supplier = catalog.supplier("Rollback-" + UUID.randomUUID()).getPublicId();
        var costs = List.of(new Proposals.Decisions.Cost(product.getPublicId(), new BigDecimal("2.50")));
        var id = propose(owner, supplier, product.getPublicId());
        var before = counts();
        // Stub behind the transactional proxy. The real call still requires the purchase transaction.
        AuditService target = AopTestUtils.getUltimateTargetObject(audit);
        doThrow(new IllegalStateException("Injected AI audit failure")).doCallRealMethod()
                .when(target).recordAiPurchase(eq(owner.userId()), eq(id), anyString());
        assertThatThrownBy(() -> purchases.confirm(owner, id, costs))
                .isInstanceOf(IllegalStateException.class).hasMessage("Injected AI audit failure");
        assertThat(counts()).isEqualTo(before);
        assertThat(jdbc.queryForObject("select status from ai_pending_actions where id=? and po_no is null",
                String.class, id)).isEqualTo("WAITING");
        var result = purchases.confirm(owner, id, costs);
        assertThat(result.status()).isEqualTo(Proposals.Status.CONFIRMED);
        assertThat(purchases.confirm(owner, id, costs)).isEqualTo(result);
        assertThat(jdbc.queryForList("select action from audit_logs where entity='PURCHASE_ORDER' and entity_id=?",
                String.class, result.poNo())).containsExactlyInAnyOrder("CREATE", "AI_ACTION");
        assertThat(counts()).isEqualTo(before.afterOnePurchase());
        assertThat(catalog.quantityOf(product)).isEqualTo(17);
    }

    @Test
    void competingConfirmationAndRejection_returnSameTerminalDecision() throws Exception {
        var owner = actors.requireActive(catalog.manager().getId());
        var product = catalog.product(catalog.category("Race"), "Rice", "4.00", 17, 2);
        var supplier = catalog.supplier("Race-" + UUID.randomUUID()).getPublicId();
        var costs = List.of(new Proposals.Decisions.Cost(product.getPublicId(), new BigDecimal("2.50")));
        var id = propose(owner, supplier, product.getPublicId());
        var before = counts();
        var ready = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var confirm = pool.submit(() -> {
                ready.await(5, TimeUnit.SECONDS);
                return purchases.confirm(owner, id, costs);
            });
            var reject = pool.submit(() -> {
                ready.await(5, TimeUnit.SECONDS);
                return purchases.reject(owner, id);
            });
            var result = confirm.get(10, TimeUnit.SECONDS);
            assertThat(reject.get(10, TimeUnit.SECONDS)).isEqualTo(result);
            assertThat(result.status()).isIn(Proposals.Status.CONFIRMED, Proposals.Status.REJECTED);
            assertThat(counts()).isEqualTo(result.status() == Proposals.Status.CONFIRMED
                    ? before.afterOnePurchase() : before);
            assertThat(catalog.quantityOf(product)).isEqualTo(17);
        }
    }

    @Test
    void simultaneousApproval_createsOneAuditedPendingOrder_andDemotionBlocksLaterAction() throws Exception {
        var manager = actors.requireActive(catalog.manager().getId());
        var product = catalog.product(catalog.category("M4"),"Test rice","4.00",17,2);
        var supplier = catalog.supplier("M4-" + UUID.randomUUID()).getPublicId();
        var costs = List.of(new Proposals.Decisions.Cost(product.getPublicId(), new BigDecimal("2.50")));
        var id = propose(manager,supplier,product.getPublicId());
        long before = jdbc.queryForObject("select count(*) from purchase_orders", Long.class);
        long movements = jdbc.queryForObject("select count(*) from stock_movements", Long.class);
        var ready = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<Proposals.Summary> approve = () -> {
                ready.await(5, TimeUnit.SECONDS);
                return purchases.confirm(manager, id, costs);
            };
            var a = pool.submit(approve);
            var b = pool.submit(approve);
            var order = a.get(10,TimeUnit.SECONDS);
            assertThat(b.get(10,TimeUnit.SECONDS)).isEqualTo(order);
            assertThat(order.status()).isEqualTo(Proposals.Status.CONFIRMED);
            assertThat(jdbc.queryForObject("select total_amount from purchase_orders where po_no=? and status='PENDING'",
                    BigDecimal.class, order.poNo())).isEqualByComparingTo("12.50");
            assertThat(jdbc.queryForObject("select count(*) from audit_logs where action='AI_ACTION' and entity_id=?",
                    Long.class,order.poNo())).isOne();
        }
        var rejected = propose(manager,supplier,product.getPublicId());
        purchases.reject(manager,rejected);
        assertThat(purchases.confirm(manager,rejected,costs).status()).isEqualTo(Proposals.Status.REJECTED);
        var waiting = propose(manager,supplier,product.getPublicId());
        jdbc.update("update users set role='STAFF' where id=?",manager.userId());
        assertThatThrownBy(() -> purchases.confirm(manager,waiting,costs)).isInstanceOf(ForbiddenException.class);
        assertThat(jdbc.queryForObject("select count(*) from purchase_orders", Long.class)).isEqualTo(before + 1);
        assertThat(jdbc.queryForObject("select count(*) from stock_movements", Long.class)).isEqualTo(movements);
        assertThat(catalog.quantityOf(product)).isEqualTo(17);
    }
}
