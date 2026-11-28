package com.psar.subscription.dto.response;

import java.math.BigDecimal;
import java.util.UUID;

/** A plan customers can buy. {@code pricePerMonth} = price ÷ months, HALF_UP (Yearly $49.99 → $4.17). */
public record SubscriptionPlanResponse(
        UUID publicId,
        String name,
        int durationMonths,
        BigDecimal price,
        BigDecimal pricePerMonth,
        String description,
        boolean freeCityDelivery
) {
}
