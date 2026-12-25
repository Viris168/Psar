package com.psar;

import com.psar.messaging.jobs.WorkSchedule;
import com.psar.messaging.outbox.OutboxRelay;
import com.psar.notification.entity.NotificationType;
import com.psar.order.dto.request.CheckoutRequest;
import com.psar.order.entity.OrderStatus;
import com.psar.order.entity.PaymentMethod;
import com.psar.order.repository.OrderRepository;
import com.psar.order.service.checkout.CheckoutService;
import com.psar.order.service.orders.AdminOrderService;
import com.psar.payment.entity.PaymentStatus;
import com.psar.promotion.entity.PromotionScope;
import com.psar.promotion.entity.PromotionType;
import com.psar.promotion.event.PromotionBroadcastEvent;
import com.psar.support.*;
import com.psar.user.entity.Role;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.rabbit.listener.RabbitListenerEndpointRegistry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.RabbitMQContainer;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@Import(RabbitTestConfiguration.class)
@TestPropertySource(properties = {"app.messaging.enabled=true", "app.messaging.notifications-enabled=true",
        "app.messaging.jobs-enabled=true", "app.messaging.promotion-page-size=1", "app.telegram.enabled=false",
        "spring.rabbitmq.listener.simple.retry.initial-interval=50ms"})
class MessagingEndToEndTest extends IntegrationTest {
    @Autowired CheckoutService checkout;
    @Autowired OrderRepository repository;
    @Autowired AdminOrderService fulfillment;
    @Autowired OrderFixtures orders;
    @Autowired CatalogFixtures catalog;
    @Autowired PaymentFixtures payments;
    @Autowired SystemFixtures system;
    @Autowired PromotionFixtures promotions;
    @Autowired SubscriptionFixtures subscriptions;
    @Autowired WorkSchedule schedule;
    @Autowired OutboxRelay relay;
    @Autowired TransactionTemplate tx;
    @Autowired JdbcTemplate jdbc;
    @Autowired ApplicationEventPublisher events;
    @Autowired RabbitMQContainer broker;
    @Autowired RabbitListenerEndpointRegistry listeners;
    @Autowired AmqpAdmin admin;

    @Test
    void checkout_brokerOutageThenRecovery_queuedVerificationAndOneReceipt() throws Exception {
        var buyer = orders.customer();
        var staff = system.user(Role.STAFF);
        var product = catalog.product(catalog.category("Resilience"), "Tea", "60.00", 20, 0);
        orders.cart(buyer, Map.of(product, 1));
        var request = new CheckoutRequest(orders.cityAddress(buyer).getPublicId(), PaymentMethod.KHQR,
                null, null, null);
        var order = tx.execute(status -> {
            var rolledBack = checkout.checkout(buyer.getId(), request);
            status.setRollbackOnly();
            return rolledBack;
        });
        assertThat(repository.findByPublicId(order.publicId())).isEmpty();
        assertThat(count("select count(*) from outbox_events where event_type='order.created'")).isZero();

        listeners.stop();
        try {
            assertThat(broker.execInContainer("rabbitmqctl", "stop_app").getExitCode()).isZero();
            order = checkout.checkout(buyer.getId(), request);
            relay.run();
            assertThat(count("select count(*) from outbox_events where event_type='order.created' and status='PENDING'")).isOne();
            assertThat(count("select quantity from products where id=?", product.getId())).isEqualTo(19);
        } finally {
            assertThat(broker.execInContainer("rabbitmqctl", "start_app").getExitCode()).isZero();
            await().atMost(Duration.ofSeconds(15)).ignoreExceptions().until(() -> admin.getQueueInfo("q.notification") != null);
            listeners.start();
        }

        var placed = repository.findByPublicId(order.publicId()).orElseThrow();
        payments.payAtBakong(placed);
        clock.advance(Duration.ofMinutes(2));
        schedule.paymentScan();
        pumpUntil(() -> {
            assertThat(payments.payment(placed).getStatus()).isEqualTo(PaymentStatus.SUCCESS);
            assertThat(repository.findById(placed.getId()).orElseThrow().getStatus()).isEqualTo(OrderStatus.PAID);
            assertThat(system.notifications(staff, NotificationType.NEW_ORDER)).hasSize(1);
            assertThat(system.notifications(buyer, NotificationType.ORDER_PAID)).hasSize(1);
        });
        // Simulate a lost acknowledgement on the receipt. A later event on the same queue acts as a barrier.
        assertThat(jdbc.update("""
                update outbox_events set status='PENDING', sent_at=null, next_attempt_at=now()
                where event_type='order.paid' and aggregate_id=?
                """, placed.getId())).isOne();
        relay.run();
        fulfillment.changeStatus(placed.getPublicId(), OrderStatus.PROCESSING, null, staff.getId());
        fulfillment.assignDriver(placed.getPublicId(), orders.driver().getPublicId());
        fulfillment.changeStatus(placed.getPublicId(), OrderStatus.OUT_FOR_DELIVERY, null, staff.getId());
        fulfillment.changeStatus(placed.getPublicId(), OrderStatus.DELIVERED, null, staff.getId());
        pumpUntil(() -> {
            assertThat(system.notifications(buyer, NotificationType.ORDER_STATUS_CHANGED)).hasSize(3);
            assertThat(system.notifications(buyer, NotificationType.POINTS_EARNED)).hasSize(1);
        });
        assertThat(count("select count(*) from point_transactions where order_id=? and type='EARN'",
                placed.getId())).isOne();
        var unpaid = payments.khqrOrder(buyer, Map.of(product, 1));
        clock.advance(Duration.ofMinutes(16));
        schedule.scan();
        pumpUntil(() -> {
            assertThat(system.notifications(buyer, NotificationType.ORDER_CANCELLED)).hasSize(1);
            assertThat(repository.findById(unpaid.getId()).orElseThrow().getStatus()).isEqualTo(OrderStatus.CANCELLED);
        });
        assertThat(count("select quantity from products where id=?", product.getId())).isEqualTo(19);
        assertThat(system.notifications(buyer, NotificationType.ORDER_PAID)).hasSize(1);
        assertThat(system.notifications(staff, NotificationType.NEW_ORDER)).hasSize(1);
        assertThat(admin.getQueueInfo("q.dead-letter").getMessageCount()).isZero();
    }

    @Test
    void promotion_restartBetweenPages_onlyEligibleMembersReceiveOneAlert() {
        var first = orders.customer();
        var excluded = orders.customer();
        var last = orders.customer();
        subscriptions.member(first);
        subscriptions.member(last);
        var promo = promotions.save(PromotionType.PERCENTAGE, PromotionScope.ALL, p -> {
            p.setMembersOnly(true);
            p.setDiscountValue(BigDecimal.TEN);
        });
        tx.executeWithoutResult(s -> events.publishEvent(new PromotionBroadcastEvent(promo.getId())));
        relay.run();
        await().atMost(Duration.ofSeconds(10)).until(() ->
                count("select count(*) from outbox_events where event_type='promotion.batch' and status='PENDING'") > 0);
        listeners.stop();
        try {
            relay.run();
        } finally {
            listeners.start();
        }
        pumpUntil(() -> assertThat(count("""
                select count(*) from promotion_broadcasts where promotion_id=? and completed_at is not null
                """, promo.getId())).isOne());
        assertThat(system.notifications(first, NotificationType.PROMOTION)).hasSize(1);
        assertThat(system.notifications(last, NotificationType.PROMOTION)).hasSize(1);
        assertThat(system.notifications(excluded, NotificationType.PROMOTION)).isEmpty();
    }

    private void pumpUntil(Runnable checks) {
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
            relay.run();
            checks.run();
        });
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }
}
