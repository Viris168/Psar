package com.psar.subscription.dto.response;

import java.time.Instant;

/**
 * Whether a customer is a member at a moment, for other modules (checkout, promotions, notifications).
 *
 * @param planName         the current period's plan; null if not a member
 * @param memberUntil      the end of the last period of the unbroken chain covering now (renewals stack, so
 *                         this is when the membership really ends); null if not a member
 * @param freeCityDelivery the current period's benefit; false if not a member
 */
public record Membership(boolean member, String planName, Instant memberUntil, boolean freeCityDelivery) {

    public static final Membership NONE = new Membership(false, null, null, false);
}
