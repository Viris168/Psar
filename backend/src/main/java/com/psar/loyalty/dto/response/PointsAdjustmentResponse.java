package com.psar.loyalty.dto.response;

import java.util.UUID;

/** The adjustment made and the balance after it. */
public record PointsAdjustmentResponse(
        UUID userPublicId,
        int delta,
        String note,
        int balance
) {
}
