package com.psar.notification.listener;

import com.psar.inventory.event.StockLowEvent;
import com.psar.loyalty.event.PointsEarnedEvent;
import com.psar.messaging.event.DomainEvent;
import com.psar.messaging.event.Route;
import com.psar.messaging.outbox.OutboxPublisher;
import com.psar.order.event.OrderPlacedEvent;
import com.psar.order.event.OrderStatusChangedEvent;
import com.psar.order.event.TrackingUpdatedEvent;
import com.psar.payment.event.LatePaymentEvent;
import com.psar.payment.event.PaymentSucceededEvent;
import com.psar.promotion.event.PromotionBroadcastEvent;
import com.psar.subscription.event.SubscriptionActivatedEvent;
import com.psar.subscription.event.SubscriptionExpiringEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Synchronous adapters. A failed outbox write aborts the same business transaction. */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.messaging", name = {"enabled", "notifications-enabled"}, havingValue = "true")
@Transactional(propagation = Propagation.MANDATORY)
public class NotificationOutbox {
    private final OutboxPublisher publisher;
    private final PromotionBatches batches;

    @EventListener
    public void placed(OrderPlacedEvent e) {
        publisher.publish(new DomainEvent(Route.ORDER_CREATED, new DomainEvent.Order(e.orderId())));
    }

    @EventListener
    public void status(OrderStatusChangedEvent e) {
        // Paid orders already have one dedicated customer receipt.
        if (!"PAID".equals(e.to())) {
            publisher.publish(new DomainEvent(e.expired() ? Route.ORDER_EXPIRED : Route.ORDER_STATUS_CHANGED,
                    new DomainEvent.History(e.historyId())));
        }
    }

    @EventListener
    public void tracking(TrackingUpdatedEvent e) {
        publisher.publish(new DomainEvent(Route.ORDER_TRACKING, new DomainEvent.Order(e.orderId())));
    }

    @EventListener
    public void paid(PaymentSucceededEvent e) {
        publisher.publish(new DomainEvent(Route.ORDER_PAID, new DomainEvent.Order(e.orderId())));
    }

    @EventListener
    public void late(LatePaymentEvent e) {
        publisher.publish(new DomainEvent(Route.PAYMENT_LATE, new DomainEvent.Payment(e.paymentId())));
    }

    @EventListener
    public void earned(PointsEarnedEvent e) {
        publisher.publish(new DomainEvent(Route.POINTS_EARNED, new DomainEvent.PointsEntry(e.transactionId())));
    }

    @EventListener
    public void stock(StockLowEvent e) {
        publisher.publish(new DomainEvent(Route.STOCK_LOW, new DomainEvent.Product(e.productId())));
    }

    @EventListener
    public void activated(SubscriptionActivatedEvent e) {
        publisher.publish(new DomainEvent(Route.SUBSCRIPTION_ACTIVATED, new DomainEvent.Subscription(e.subscriptionId())));
    }

    @EventListener
    public void expiring(SubscriptionExpiringEvent e) {
        publisher.publish(new DomainEvent(Route.SUBSCRIPTION_EXPIRING, new DomainEvent.Subscription(e.subscriptionId())));
    }

    @EventListener
    public void broadcast(PromotionBroadcastEvent e) {
        batches.start(e.promotionId());
    }
}
