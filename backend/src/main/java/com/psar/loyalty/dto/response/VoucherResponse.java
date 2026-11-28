package com.psar.loyalty.dto.response;

import com.psar.loyalty.entity.RedemptionStatus;
import com.psar.loyalty.entity.RewardType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * One of my vouchers. The reward is shown as it was when redeemed. {@code status} is EXPIRED once
 * {@code expiresAt} has passed, even before the nightly job writes it. {@code usedOrderNumber} /
 * {@code usedOrderPublicId} only when USED.
 */
public record VoucherResponse(
        UUID publicId,
        String code,
        String rewardName,
        RewardType rewardType,
        BigDecimal discountAmount,
        RewardProductResponse product,
        int pointsUsed,
        RedemptionStatus status,
        Instant expiresAt,
        Instant redeemedAt,
        String usedOrderNumber,
        UUID usedOrderPublicId
) {
}
