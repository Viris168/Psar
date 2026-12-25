package com.psar.notification.listener;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.psar.loyalty.service.PointsLedger;
import com.psar.messaging.event.EventEnvelope;
import com.psar.messaging.event.Route;
import com.psar.messaging.outbox.MessageProcessor;
import com.psar.notification.entity.NotificationType;
import com.psar.notification.service.NotificationService;
import com.psar.order.service.OrderLookupService;
import com.psar.payment.service.LatePaymentLookup;
import com.psar.subscription.event.SubscriptionActivatedEvent;
import com.psar.subscription.event.SubscriptionExpiringEvent;
import com.psar.subscription.service.SubscriptionNoticeService;
import lombok.RequiredArgsConstructor;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.Clock;
import java.time.ZoneId;
import java.util.List;

@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.messaging", name = {"enabled", "notifications-enabled"}, havingValue = "true")
public class NotificationConsumer {
    private static final ZoneId SHOP_ZONE = ZoneId.of("Asia/Phnom_Penh");
    private final ObjectMapper mapper;
    private final MessageProcessor processor;
    private final OrderNotificationListener orders;
    private final PaymentNotificationListener payments;
    private final LatePaymentLookup latePayment;
    private final SubscriptionNotificationListener subscriptions;
    private final PointsNotificationListener points;
    private final LowStockNotificationListener stock;
    private final PromotionBatches batches;
    private final NotificationService notifications;
    private final OrderLookupService orderLookup;
    private final SubscriptionNoticeService notices;
    private final PointsLedger ledger;
    private final Clock clock;

    @RabbitListener(queues = "q.notification")
    public void receive(Message message) throws IOException {
        EventEnvelope e = decode(message);
        processor.processOnce("q.notification", e.eventId(), () -> dispatch(e));
    }

    @RabbitListener(queues = "q.promotion.broadcast")
    public void broadcast(Message message) throws IOException {
        EventEnvelope e = decode(message);
        Route route = Route.forKey(e.routingKey());
        if (route != Route.PROMOTION_LAUNCHED && route != Route.PROMOTION_BATCH) {
            throw new IllegalArgumentException("Unexpected promotion route");
        }
        processor.processOnce("q.promotion.broadcast", e.eventId(), () -> batches.page(e.aggregateId()));
    }

    private EventEnvelope decode(Message message) throws IOException {
        var envelope = mapper.readValue(message.getBody(), EventEnvelope.class);
        if (!envelope.routingKey().equals(message.getMessageProperties().getReceivedRoutingKey())) {
            throw new IllegalArgumentException("Unexpected routing key");
        }
        return envelope;
    }

    private void dispatch(EventEnvelope e) {
        long id = e.aggregateId();
        String key = e.routingKey() + ":" + id;
        switch (Route.forKey(e.routingKey())) {
            case ORDER_CREATED -> orders.notifyStaff(key, id);
            case ORDER_PAID -> payments.notifyPaid(key, id);
            case ORDER_STATUS_CHANGED, ORDER_EXPIRED ->
                    orders.notifyCustomer("order.history:" + id, orderLookup.transition(id));
            case ORDER_TRACKING -> orderLookup.trackedOrder(id).ifPresent(order ->
                    notifications.notifyUsersOnce("tracking:" + e.eventId(), List.of(order.userId()),
                            NotificationType.ORDER_STATUS_CHANGED, "Tracking updated for " + order.orderNo(),
                            "Open your order to see the latest courier tracking details.",
                            "/account/orders/" + order.publicId()));
            case PAYMENT_LATE -> latePayment.outstandingOrderId(id).ifPresent(order -> payments.notifyLate(key, order));
            case POINTS_EARNED -> points.notify(key, ledger.earnedEntry(id));
            case STOCK_LOW -> stock.notify(key + ":" + clock.instant().atZone(SHOP_ZONE).toLocalDate(), id);
            case SUBSCRIPTION_ACTIVATED -> notices.activeRecipient(id, clock.instant(), false)
                    .ifPresent(user -> subscriptions.notifyActivated(key, new SubscriptionActivatedEvent(user, id)));
            case SUBSCRIPTION_EXPIRING -> notices.activeRecipient(id, clock.instant(), true)
                    .ifPresent(user -> subscriptions.notifyExpiring(key, new SubscriptionExpiringEvent(user, id)));
            default -> throw new IllegalArgumentException("Unexpected notification route");
        }
    }
}
