package com.psar.ai;

import com.psar.ai.service.action.Proposals;
import com.psar.ai.service.action.PurchaseActions;
import com.psar.ai.service.tool.Actor;
import com.psar.common.exception.ForbiddenException;
import com.psar.support.CatalogFixtures;
import com.psar.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.*;

/** Uses a disposable store because independent transactions must see the same committed proposal. */
@TestPropertySource(properties={"app.ai.enabled=true","app.ai.provider=ollama","app.ai.chat-model=fixture",
        "app.ai.embedding-model=fixture","app.ai.memory.personal-enabled=false","app.ai.memory.redis-enabled=false"})
class M4PurchaseRaceIT extends IntegrationTest {
    @Autowired CatalogFixtures catalog;
    @Autowired JdbcTemplate jdbc;
    @Autowired PurchaseActions purchases;
    @Autowired Actor.Resolver actors;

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
