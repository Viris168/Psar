package com.psar.subscription.dto.response;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** A plan for admins (active and inactive). {@code pricePerMonth} = price ÷ months, HALF_UP. */
public record AdminSubscriptionPlanResponse(
        UUID publicId,
        String name,
        int durationMonths,
        BigDecimal price,
        BigDecimal pricePerMonth,
        String description,
        boolean freeCityDelivery,
        boolean active,
        Instant createdAt,
        Instant updatedAt
) {
}
