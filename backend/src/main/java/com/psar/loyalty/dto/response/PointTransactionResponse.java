package com.psar.loyalty.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.UUID;

/** One line of a customer's points history. Never internal ids. */
public record PointTransactionResponse(
        @Schema(description = "EARN, REDEEM, EXPIRE, REFUND or ADJUST") String type,
        @Schema(description = "+ added, − taken") int points,
        @Schema(description = "Rows that add points: how many are still unspent") Integer remaining,
        @Schema(description = "Rows that add points: when the unspent rest expires") Instant expiresAt,
        @Schema(description = "EARN / REFUND: the order") String orderNo,
        UUID orderPublicId,
        @Schema(description = "REDEEM: the reward") String rewardName,
        String note,
        Instant createdAt
) {
}
