package com.psar.subscription.dto.response;

import java.time.Instant;
import java.util.UUID;

/**
 * What a subscription notification says, for the notification module (which can't use subscription entities).
 * Not an API response.
 *
 * @param memberUntil the end of the customer's last ACTIVE period (renewals stack, so the real end)
 */
public record SubscriptionNotice(UUID publicId, String planName, Instant startDate, Instant endDate,
                                 boolean freeCityDelivery, Instant memberUntil) {
}
