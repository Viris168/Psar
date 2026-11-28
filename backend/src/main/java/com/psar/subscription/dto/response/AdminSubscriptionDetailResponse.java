package com.psar.subscription.dto.response;

import com.psar.subscription.entity.SubscriptionStatus;
import com.psar.user.dto.response.UserSummary;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** One subscription period with its payment ({@link AdminSubscriptionResponse} + {@code payment}). */
public record AdminSubscriptionDetailResponse(
        UUID publicId,
        UserSummary user,
        String planName,
        int durationMonths,
        BigDecimal pricePaid,
        boolean freeCityDelivery,
        SubscriptionStatus status,
        Instant expiresAt,
        Instant startDate,
        Instant endDate,
        Instant paidAt,
        Instant reminderSentAt,
        Instant cancelledAt,
        UserSummary cancelledBy,
        String cancelReason,
        Instant createdAt,
        SubscriptionPaymentResponse payment
) {
}
