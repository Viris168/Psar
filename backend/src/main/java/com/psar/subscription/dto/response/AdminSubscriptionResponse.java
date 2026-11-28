package com.psar.subscription.dto.response;

import com.psar.subscription.entity.SubscriptionStatus;
import com.psar.user.dto.response.UserSummary;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * A subscription period on the admin screens (list, a customer's periods). Plan fields are the copies taken at
 * purchase. {@code startDate} inclusive, {@code endDate} exclusive; both null until paid.
 *
 * @param cancelledBy the admin who cancelled a paid period; null if never cancelled or cancelled as unpaid
 */
public record AdminSubscriptionResponse(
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
        Instant createdAt
) {
}
