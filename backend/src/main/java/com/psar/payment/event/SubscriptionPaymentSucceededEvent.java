package com.psar.payment.event;

import java.time.Instant;

/**
 * A gateway payment was confirmed for a subscription period. Published <b>inside</b> the confirming transaction:
 * the subscription module activates the period with a plain {@code @EventListener} (same transaction).
 * Subscription payments are never LATE: nothing was reserved, so even a payment after the 15 minutes activates
 * its period. Ids only.
 */
public record SubscriptionPaymentSucceededEvent(Long paymentId, Long subscriptionId, Instant paidAt) {
}
