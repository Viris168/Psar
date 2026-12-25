package com.psar.notification.listener;

import com.psar.inventory.event.StockLowEvent;
import com.psar.messaging.event.EventEnvelope;
import com.psar.notification.entity.NotificationType;
import com.psar.order.entity.Order;
import com.psar.order.entity.OrderStatus;
import com.psar.order.entity.PaymentMethod;
import com.psar.order.event.OrderPlacedEvent;
import com.psar.order.service.orders.AdminOrderService;
import com.psar.order.service.orders.OrderWorkflow;
import com.psar.payment.job.PaymentCheckJob;
import com.psar.promotion.entity.PromotionScope;
import com.psar.promotion.entity.PromotionType;
import com.psar.promotion.event.PromotionBroadcastEvent;
import com.psar.subscription.event.SubscriptionActivatedEvent;
import com.psar.support.*;
import com.psar.user.entity.Role;
import com.psar.user.entity.User;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;

@TestPropertySource(properties = {"app.messaging.enabled=true", "app.messaging.notifications-enabled=true",
        "app.messaging.promotion-page-size=2", "spring.rabbitmq.listener.simple.auto-startup=false"})
class NotificationQueueTest extends IntegrationTest {
    @Autowired TransactionTemplate tx;
    @Autowired JdbcTemplate jdbc;
    @Autowired ApplicationEventPublisher events;
    @Autowired NotificationConsumer consumer;
    @Autowired OrderFixtures orders;
    @Autowired PaymentFixtures payments;
    @Autowired SubscriptionFixtures subscriptions;
    @Autowired PromotionFixtures promotions;
    @Autowired CatalogFixtures catalog;
    @Autowired SystemFixtures system;
    @Autowired PaymentCheckJob checks;
    @Autowired OrderWorkflow workflow;
    @Autowired AdminOrderService admin;

    @Test
    void orderPaid_redelivered_staffAndOwnerNotifiedOnce() throws Exception {
        User staff = system.user(Role.STAFF);
        User user = orders.customer();
        Order order = payments.khqrOrder(user, Map.of(product(), 1));
        payments.payAtBakong(order);
        clock.advance(Duration.ofMinutes(2));
        checks.checkPayments();
        assertThat(system.notifications(staff, NotificationType.NEW_ORDER)).isEmpty();
        twice("order.paid", order.getId());
        assertThat(system.notifications(staff, NotificationType.NEW_ORDER)).hasSize(1);
        assertThat(system.notifications(user, NotificationType.ORDER_PAID)).hasSize(1);
    }

    @Test
    void orderExpired_latePayment_oneCancellationAndManagerAlert() throws Exception {
        User user = orders.customer();
        User manager = system.user(Role.MANAGER);
        Order order = payments.khqrOrder(user, Map.of(product(), 1));
        clock.advance(Duration.ofMinutes(16));
        assertThat(workflow.expire(order.getId())).isTrue();
        twice("order.expired", history(order, "CANCELLED"));
        assertThat(system.notifications(user, NotificationType.ORDER_CANCELLED)).hasSize(1);
        payments.payAtBakong(order);
        checks.checkPayments();
        twice("payment.late", payments.payment(order).getId());
        assertThat(system.notifications(manager, NotificationType.PAYMENT_LATE)).hasSize(1);
    }

    @Test
    void latePayment_refundedBeforeConsumption_skipsStaleAlert() throws Exception {
        User manager = system.user(Role.MANAGER);
        Order order = payments.khqrOrder(Map.of(product(), 1));
        clock.advance(Duration.ofMinutes(16));
        assertThat(workflow.expire(order.getId())).isTrue();
        payments.payAtBakong(order);
        checks.checkPayments();
        long paymentId = payments.payment(order).getId();
        jdbc.update("UPDATE payments SET refund_required=false WHERE id=?", paymentId);
        twice("payment.late", paymentId);
        assertThat(system.notifications(manager, NotificationType.PAYMENT_LATE)).isEmpty();
    }

    @Test
    void codPlaced_twoChangesBeforeDelivery_preservesHistoryAndOwner() throws Exception {
        User user = orders.customer();
        User staff = system.user(Role.STAFF);
        var order = orders.order(user, orders.cityAddress(user), PaymentMethod.CASH_ON_DELIVERY,
                OrderStatus.CONFIRMED, Map.of(product(), 1));
        publish(new OrderPlacedEvent(order.getId()));
        twice("order.created", order.getId());
        assertThat(system.notifications(staff, NotificationType.NEW_ORDER)).hasSize(1);
        move(order, OrderStatus.PROCESSING);
        move(order, OrderStatus.CANCELLED);
        twice("order.status.changed", history(order, "PROCESSING"));
        twice("order.status.changed", history(order, "CANCELLED"));
        assertThat(system.notifications(user, NotificationType.ORDER_STATUS_CHANGED)).singleElement()
                .satisfies(row -> assertThat(row.getMessage()).contains("processing"));
        assertThat(system.notifications(user, NotificationType.ORDER_CANCELLED)).hasSize(1);
    }

    @Test
    void trackingAdded_onlyOwnerReceivesLink() throws Exception {
        User user = orders.customer();
        User other = orders.customer();
        var order = orders.order(user, orders.provinceAddress(user, orders.deliveryCompany("1.00")),
                PaymentMethod.KHQR, OrderStatus.PROCESSING, Map.of(product(), 1));
        admin.setTrackingNo(order.getPublicId(), "TEST-123");
        twice("order.tracking.updated", order.getId());
        assertThat(system.notifications(user, NotificationType.ORDER_STATUS_CHANGED)).hasSize(1);
        assertThat(system.notifications(other, NotificationType.ORDER_STATUS_CHANGED)).isEmpty();
    }

    @Test
    void pointsEarned_duplicate_oneNotification() throws Exception {
        User user = orders.customer();
        Order order = orders.order(user, orders.cityAddress(user), PaymentMethod.CASH_ON_DELIVERY,
                OrderStatus.OUT_FOR_DELIVERY, Map.of(product(), 1));
        move(order, OrderStatus.DELIVERED);
        long entry = jdbc.queryForObject("SELECT id FROM point_transactions WHERE order_id=? AND type='EARN'",
                Long.class, order.getId());
        twice("points.earned", entry);
        assertThat(system.notifications(user, NotificationType.POINTS_EARNED)).hasSize(1);
    }

    @Test
    void subscriptionActivated_duplicate_ownerOnly() throws Exception {
        User user = orders.customer();
        User other = orders.customer();
        var period = subscriptions.member(user);
        publish(new SubscriptionActivatedEvent(user.getId(), period.getId()));
        twice("subscription.activated", period.getId());
        assertThat(system.notifications(user, NotificationType.SUBSCRIPTION_ACTIVATED)).hasSize(1);
        assertThat(system.notifications(other, NotificationType.SUBSCRIPTION_ACTIVATED)).isEmpty();
    }

    @Test
    void stockLow_twoDistinctEvents_sameDayOnce() throws Exception {
        User manager = system.user(Role.MANAGER);
        var product = catalog.product(catalog.category("Alert"), "Low", "1.00", 1, 5);
        publish(new StockLowEvent(product.getId()));
        publish(new StockLowEvent(product.getId()));
        var ids = jdbc.queryForList("SELECT id FROM outbox_events WHERE event_type='stock.low' AND aggregate_id=?",
                UUID.class, product.getId());
        assertThat(ids).hasSizeGreaterThanOrEqualTo(2);
        for (var id : ids) {
            consumer.receive(message(id));
        }
        assertThat(system.notifications(manager, NotificationType.LOW_STOCK)).hasSize(1);
    }

    @Test
    void broadcast_membersOnly_replayEachPageResumesCursor() throws Exception {
        User first = orders.customer();
        User excluded = orders.customer();
        User last = orders.customer();
        subscriptions.member(first);
        subscriptions.member(last);
        var promo = promotions.save(PromotionType.PERCENTAGE, PromotionScope.ALL, p -> {
            p.setMembersOnly(true);
            p.setDiscountValue(BigDecimal.TEN);
        });
        publish(new PromotionBroadcastEvent(promo.getId()));
        long batch = jdbc.queryForObject("SELECT id FROM promotion_broadcasts WHERE promotion_id=?", Long.class, promo.getId());
        for (int pages = 0; pages < 100; pages++) {
            var pending = jdbc.queryForList("""
                    SELECT id FROM outbox_events e WHERE event_type IN ('promotion.launched','promotion.batch')
                    AND aggregate_id=? AND NOT EXISTS (SELECT 1 FROM processed_messages WHERE event_id=e.id)
                    """, UUID.class, batch);
            if (pending.isEmpty()) {
                break;
            }
            assertThat(pending).hasSize(1);
            consumer.broadcast(message(pending.getFirst()));
            consumer.broadcast(message(pending.getFirst()));
        }
        assertThat(jdbc.queryForObject("SELECT completed_at is not null FROM promotion_broadcasts WHERE id=?",
                Boolean.class, batch)).isTrue();
        assertThat(system.notifications(first, NotificationType.PROMOTION)).hasSize(1);
        assertThat(system.notifications(last, NotificationType.PROMOTION)).hasSize(1);
        assertThat(system.notifications(excluded, NotificationType.PROMOTION)).isEmpty();
    }

    @Test
    void notification_writeFails_rollsBackClaim() throws Exception {
        User staff = system.user(Role.STAFF);
        User user = orders.customer();
        Order order = orders.order(user, orders.cityAddress(user), PaymentMethod.CASH_ON_DELIVERY,
                OrderStatus.CONFIRMED, Map.of(product(), 1));
        publish(new OrderPlacedEvent(order.getId()));
        var id = eventId("order.created", order.getId());
        jdbc.execute("ALTER TABLE notifications ADD CONSTRAINT fail_test CHECK (user_id <> " + staff.getId() + ") NOT VALID");
        try {
            assertThatThrownBy(() -> consumer.receive(message(id))).isInstanceOf(RuntimeException.class);
            assertThat(jdbc.queryForObject("select count(*) from processed_messages where event_id=?",
                    Integer.class, id)).isZero();
        } finally {
            jdbc.execute("ALTER TABLE notifications DROP CONSTRAINT fail_test");
        }
        consumer.receive(message(id));
        assertThat(system.notifications(staff, NotificationType.NEW_ORDER)).hasSize(1);
    }

    @Test
    void dispatch_wrongRoutingKeyRejectedBeforeClaim() throws Exception {
        var period = subscriptions.member(orders.customer());
        publish(new SubscriptionActivatedEvent(period.getUserId(), period.getId()));
        var id = eventId("subscription.activated", period.getId());
        var malformed = message(id);
        malformed.getMessageProperties().setReceivedRoutingKey("stock.low");
        assertThatIllegalArgumentException().isThrownBy(() -> consumer.receive(malformed));
        assertThat(jdbc.queryForObject("select count(*) from processed_messages where event_id=?",
                Integer.class, id)).isZero();
    }

    @Test
    void telegram_disabled_inAppStillDelivered() throws Exception {
        User user = orders.customer();
        var period = subscriptions.member(user);
        publish(new SubscriptionActivatedEvent(user.getId(), period.getId()));
        twice("subscription.activated", period.getId());
        assertThat(system.notifications(user, NotificationType.SUBSCRIPTION_ACTIVATED)).hasSize(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM notification_deliveries WHERE user_id=? AND channel='TELEGRAM'
                """, Integer.class, user.getId())).isZero();
    }

    private void move(Order order, OrderStatus status) {
        tx.executeWithoutResult(t -> workflow.move(workflow.lock(order.getPublicId()), status, null, null));
    }

    private long history(Order order, String status) {
        return jdbc.queryForObject("SELECT id FROM order_status_history WHERE order_id=? AND status=?",
                Long.class, order.getId(), status);
    }

    private com.psar.catalog.entity.Product product() {
        return catalog.product(catalog.category("Test " + UUID.randomUUID()), "Fruit", "60.00", 20, 0);
    }

    private void publish(Object event) {
        tx.executeWithoutResult(t -> events.publishEvent(event));
    }

    private UUID eventId(String key, long aggregateId) {
        return jdbc.queryForObject("SELECT id FROM outbox_events WHERE event_type=? AND aggregate_id=?",
                UUID.class, key, aggregateId);
    }

    private void twice(String key, long aggregateId) throws Exception {
        var id = eventId(key, aggregateId);
        consumer.receive(message(id));
        consumer.receive(message(id));
    }

    private Message message(UUID id) throws Exception {
        EventEnvelope e = new MessagingFixtures(jdbc, objectMapper).capture(id);
        Message message = new Message(objectMapper.writeValueAsBytes(e));
        message.getMessageProperties().setReceivedRoutingKey(e.routingKey());
        return message;
    }
}
