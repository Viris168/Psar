package com.psar.ai;

import com.psar.order.entity.OrderStatus;
import com.psar.order.entity.PaymentMethod;
import com.psar.support.CatalogFixtures;
import com.psar.support.LoyaltyFixtures;
import com.psar.support.OrderFixtures;
import com.psar.support.ReportFixtures;
import com.psar.support.SubscriptionFixtures;
import com.psar.support.SystemFixtures;
import com.psar.user.entity.Role;
import com.psar.user.entity.User;
import com.psar.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.UUID;

/** Import into a rollback-only IntegrationTest. Reuses the two Task 10 deliveries unchanged. */
@RequiredArgsConstructor
public class AiFixtures {
    private final JdbcTemplate jdbc;
    private final UserRepository users;
    private final OrderFixtures orders;
    private final CatalogFixtures catalog;
    private final SystemFixtures system;
    private final LoyaltyFixtures loyalty;
    private final SubscriptionFixtures subscriptions;

    public record Data(ReportFixtures reports, User member, User other, UUID otherOrder,
                       User staff, User manager, User admin, UUID memberChat, UUID otherChat,
                       UUID managerChat, UUID action, UUID product, UUID supplier,
                       int stock, long purchaseOrders, long movements) {}

    @Transactional(propagation = Propagation.MANDATORY)
    public Data seed() {
        var reports = ReportFixtures.seed(orders, catalog, jdbc);
        var member = users.findById(jdbc.queryForObject("select user_id from orders where id=?",
                Long.class, reports.januaryOrder())).orElseThrow();
        var other = orders.customer();
        var product = catalog.product(catalog.category("Chat"), "C", "2.00", 10, 1);
        var otherOrder = orders.order(other, orders.cityAddress(other), PaymentMethod.CASH_ON_DELIVERY,
                OrderStatus.CONFIRMED, Map.of(product, 1));
        loyalty.givePoints(member, 80);
        loyalty.givePoints(other, 10);
        subscriptions.member(member);

        var manager = catalog.manager();
        var supplier = catalog.supplier("Demo supplier");
        UUID productA = jdbc.queryForObject("""
                update products set supplier_id=? where id=(
                    select product_id from order_items where order_id=? and product_name='A'
                ) returning public_id
                """, UUID.class, supplier.getId(), reports.januaryOrder());
        UUID chat = conversation(manager);
        UUID action = jdbc.queryForObject("""
                insert into ai_pending_actions(conversation_id,user_id,client_message_id,action_type,payload,expires_at)
                values (?, ?, ?, 'CREATE_PURCHASE_ORDER',
                    jsonb_build_object('supplierId', ?, 'items', jsonb_build_array(
                        jsonb_build_object('productId', ?, 'quantity', 5))),
                    now() + interval '15 minutes') returning id
                """, UUID.class, chat, manager.getId(), OfflineAi.TURN, supplier.getPublicId(), productA);
        return new Data(reports, member, other, otherOrder.getPublicId(), orders.driver(), manager,
                system.user(Role.ADMIN), conversation(member), conversation(other), chat, action,
                productA, supplier.getPublicId(),
                jdbc.queryForObject("select quantity from products where public_id=?", Integer.class, productA),
                jdbc.queryForObject("select count(*) from purchase_orders", Long.class),
                jdbc.queryForObject("select count(*) from stock_movements", Long.class));
    }

    private UUID conversation(User owner) {
        return jdbc.queryForObject("insert into chat_conversations(user_id,title) values (?, 'My order') returning id",
                UUID.class, owner.getId());
    }
}
