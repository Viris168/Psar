package com.psar.messaging.event;

import com.psar.messaging.event.DomainEvent.*;

import java.util.Arrays;

/** Version 1 allowlist. Never resolve a class name supplied by a broker message. */
public enum Route {
    ORDER_CREATED("order.created", Order.class),
    ORDER_PAID("order.paid", Order.class),
    ORDER_STATUS_CHANGED("order.status.changed", History.class),
    ORDER_TRACKING("order.tracking.updated", Order.class),
    ORDER_EXPIRED("order.expired", History.class),
    PAYMENT_LATE("payment.late", Payment.class),
    POINTS_EARNED("points.earned", PointsEntry.class),
    STOCK_LOW("stock.low", Product.class),
    SUBSCRIPTION_ACTIVATED("subscription.activated", Subscription.class),
    SUBSCRIPTION_EXPIRING("subscription.expiring", Subscription.class),
    PROMOTION_LAUNCHED("promotion.launched", Broadcast.class),
    PROMOTION_BATCH("promotion.batch", Broadcast.class),
    PAYMENT_CHECK("payment.check.requested", JobOccurrence.class),
    SUBSCRIPTION_EXPIRY("subscription.expiry.requested", JobOccurrence.class),
    SUBSCRIPTION_UNPAID("subscription.unpaid.requested", JobOccurrence.class),
    ORDER_EXPIRY("order.expiry.requested", JobOccurrence.class),
    PROMOTION_SCAN("promotion.scan.requested", JobOccurrence.class),
    LOYALTY_EXPIRY("loyalty.expiry.requested", JobOccurrence.class),
    TOKEN_CLEANUP("token.cleanup.requested", JobOccurrence.class),
    STOCK_SCAN("stock.scan.requested", JobOccurrence.class),
    DELIVERY_SCAN("delivery.scan.requested", JobOccurrence.class),
    CART_SCAN("cart.scan.requested", JobOccurrence.class),
    SUMMARY("summary.requested", JobOccurrence.class),
    MEMORY_EXTRACT("ai.memory.extract.requested", MemoryJob.class),
    DOCUMENT_UPLOADED("document.uploaded", DocumentVersion.class),
    TELEGRAM_SEND("telegram.send.requested", Delivery.class);

    private final String key;
    private final Class<? extends Reference> payloadType;

    Route(String key, Class<? extends Reference> payloadType) {
        this.key = key;
        this.payloadType = payloadType;
    }

    public String key() {
        return key;
    }

    public Class<? extends Reference> payloadType() {
        return payloadType;
    }

    public static Route forKey(String key) {
        return Arrays.stream(values()).filter(route -> route.key.equals(key)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown event routing key"));
    }
}
