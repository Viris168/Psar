package com.psar.subscription.event;

/**
 * A paid period became ACTIVE (Agent B publishes it from {@code SubscriptionActivation}). Published inside the
 * confirming transaction; notification listeners use AFTER_COMMIT. Ids only.
 */
public record SubscriptionActivatedEvent(Long userId, Long subscriptionId) {
}
