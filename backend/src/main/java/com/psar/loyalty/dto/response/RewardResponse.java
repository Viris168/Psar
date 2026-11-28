package com.psar.loyalty.dto.response;

import com.psar.loyalty.entity.RewardType;

import java.math.BigDecimal;
import java.util.UUID;

/** A reward in the public catalog. {@code stock} null = unlimited; {@code inStock} false = none left. */
public record RewardResponse(
        UUID publicId,
        String name,
        String description,
        String imageUrl,
        int pointsCost,
        RewardType rewardType,
        RewardProductResponse product,
        BigDecimal discountAmount,
        Integer stock,
        boolean inStock,
        int voucherValidDays
) {
}
