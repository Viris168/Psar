package com.psar.subscription.dto.response;

import java.time.Instant;

/**
 * My membership now, and the purchase waiting for payment if there is one.
 *
 * @param planName         the current period's plan; null if not a member
 * @param memberUntil      when the membership really ends (renewals bought early included); null if not a member
 * @param freeCityDelivery the current period's benefit; false if not a member
 * @param pending          the unpaid purchase (with its KHQR) or null
 */
public record MySubscriptionResponse(
        boolean member,
        String planName,
        Instant memberUntil,
        boolean freeCityDelivery,
        SubscriptionResponse pending
) {
}
