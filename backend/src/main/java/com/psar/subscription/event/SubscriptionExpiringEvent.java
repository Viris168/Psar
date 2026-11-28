package com.psar.subscription.event;

/**
 * A customer's membership ends within 3 days and nothing is stacked after {@code subscriptionId} (their last
 * ACTIVE period). Published once per period by {@code SubscriptionExpiryJob} (its {@code reminder_sent_at} is set
 * in the same transaction); notification listeners use AFTER_COMMIT. Ids only.
 */
public record SubscriptionExpiringEvent(Long userId, Long subscriptionId) {
}
