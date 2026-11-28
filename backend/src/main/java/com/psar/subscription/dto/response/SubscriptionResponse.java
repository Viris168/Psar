package com.psar.subscription.dto.response;

import com.psar.payment.dto.response.CustomerPaymentResponse;
import com.psar.subscription.entity.SubscriptionStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * One of my subscription periods, with the plan as it was when bought. PENDING: pay {@code payment.qrString}
 * before {@code expiresAt}. ACTIVE / EXPIRED: {@code startDate} (inclusive) to {@code endDate} (exclusive); a
 * renewal bought early starts when the current period ends. {@code payment} is null only if none exists.
 */
public record SubscriptionResponse(
        UUID publicId,
        String planName,
        int durationMonths,
        BigDecimal pricePaid,
        boolean freeCityDelivery,
        SubscriptionStatus status,
        Instant expiresAt,
        Instant startDate,
        Instant endDate,
        Instant paidAt,
        Instant cancelledAt,
        Instant createdAt,
        CustomerPaymentResponse payment
) {
}
