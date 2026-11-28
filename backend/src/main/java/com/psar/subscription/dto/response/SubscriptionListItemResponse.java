package com.psar.subscription.dto.response;

import com.psar.subscription.entity.SubscriptionStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** A row of my subscription history (the payment is on the detail). */
public record SubscriptionListItemResponse(
        UUID publicId,
        String planName,
        int durationMonths,
        BigDecimal pricePaid,
        SubscriptionStatus status,
        Instant startDate,
        Instant endDate,
        Instant paidAt,
        Instant cancelledAt,
        Instant createdAt
) {
}
