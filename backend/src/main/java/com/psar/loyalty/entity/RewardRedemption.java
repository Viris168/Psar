package com.psar.loyalty.entity;

import com.psar.common.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

/**
 * A voucher: a reward a customer redeemed, with the reward copied as it was. {@code status} and
 * {@code usedOrderId} are read-only here: they change only through the atomic updates in
 * {@code RewardRedemptionRepository} (use / give back / expire), so two checkouts can never both use it.
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "reward_redemptions")
public class RewardRedemption extends BaseEntity {

    @Column(name = "public_id", nullable = false, unique = true, updatable = false)
    private UUID publicId = UUID.randomUUID();

    @Column(name = "user_id", nullable = false, updatable = false)
    private Long userId;

    @Column(name = "reward_id", nullable = false, updatable = false)
    private Long rewardId;

    @Column(name = "reward_name", nullable = false, length = 150, updatable = false)
    private String rewardName;

    @Enumerated(EnumType.STRING)
    @Column(name = "reward_type", nullable = false, length = 20, updatable = false)
    private RewardType rewardType;

    @Column(name = "product_id", updatable = false)
    private Long productId;

    @Column(name = "discount_amount", precision = 12, scale = 2, updatable = false)
    private BigDecimal discountAmount;

    @Column(name = "points_used", nullable = false, updatable = false)
    private int pointsUsed;

    @Column(name = "voucher_code", nullable = false, unique = true, length = 30, updatable = false)
    private String voucherCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20, updatable = false)
    private RedemptionStatus status = RedemptionStatus.AVAILABLE;

    @Column(name = "used_order_id", insertable = false, updatable = false)
    private Long usedOrderId;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    /** A new AVAILABLE voucher for {@code reward}, bought with {@code pointsUsed} points. */
    public static RewardRedemption of(Long userId, Reward reward, int pointsUsed, String voucherCode,
                                      Instant expiresAt) {
        RewardRedemption redemption = new RewardRedemption();
        redemption.userId = userId;
        redemption.rewardId = reward.getId();
        redemption.rewardName = reward.getName();
        redemption.rewardType = reward.getRewardType();
        redemption.productId = reward.getProductId();
        redemption.discountAmount = reward.getDiscountAmount();
        redemption.pointsUsed = pointsUsed;
        redemption.voucherCode = normaliseCode(voucherCode);
        redemption.expiresAt = expiresAt;
        return redemption;
    }

    /** How customer input and stored codes are compared: trimmed, upper-case; blank → null. */
    public static String normaliseCode(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        return code.trim().toUpperCase(Locale.ROOT);
    }
}
