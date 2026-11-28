package com.psar.loyalty.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.List;

/** The customer's balance and what expires soon. */
public record MyPointsResponse(
        int balance,
        @Schema(description = "Points that expire within the next " + MyPointsResponse.SOON_DAYS + " days")
        int expiringSoon,
        @Schema(description = "When the first of them expire; null if none") Instant nextExpiryAt,
        @Schema(description = "Each batch expiring soon, first first") List<ExpiringPoints> expiring
) {

    public static final int SOON_DAYS = 30;

    public record ExpiringPoints(int points, Instant expiresAt) {
    }
}
