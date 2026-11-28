package com.psar.subscription.dto.response;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * A period's KHQR payment on the admin screens. {@code refundRequired}: an admin cancelled the paid period, so
 * the money goes back by hand ({@code POST /api/admin/payments/{publicId}/refunded}).
 */
public record SubscriptionPaymentResponse(
        UUID publicId,
        String method,
        String status,
        BigDecimal amount,
        String currency,
        Instant expiresAt,
        Instant paidAt,
        boolean refundRequired
) {
}
