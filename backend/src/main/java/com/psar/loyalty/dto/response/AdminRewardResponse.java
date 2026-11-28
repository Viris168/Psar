package com.psar.loyalty.dto.response;

import com.psar.loyalty.entity.RewardType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** A reward as admins see it. {@code stock} null = unlimited. */
public record AdminRewardResponse(
        UUID publicId,
        String name,
        String description,
        String imageUrl,
        int pointsCost,
        RewardType rewardType,
        RewardProductResponse product,
        BigDecimal discountAmount,
        Integer stock,
        int voucherValidDays,
        boolean active,
        Instant createdAt,
        Instant updatedAt
) {
}
