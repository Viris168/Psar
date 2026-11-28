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
import lombok.Setter;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * A reward customers can buy with points. {@code stock} (null = unlimited) is read-only here like
 * {@code promotions.used_count}: redeeming lowers it with an atomic UPDATE, so a stale save never overwrites it.
 * Admins set it with {@code RewardRepository.setStock}.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "rewards")
public class Reward extends BaseEntity {

    @Setter(AccessLevel.NONE)
    @Column(name = "public_id", nullable = false, unique = true, updatable = false)
    private UUID publicId = UUID.randomUUID();

    @Column(name = "name", nullable = false, length = 150)
    private String name;

    @Column(name = "description")
    private String description;

    @Column(name = "image_url", length = 500)
    private String imageUrl;

    @Column(name = "points_cost", nullable = false)
    private int pointsCost;

    @Enumerated(EnumType.STRING)
    @Column(name = "reward_type", nullable = false, length = 20)
    private RewardType rewardType;

    /** FREE_PRODUCT only (internal id; the API uses the product's public id). */
    @Column(name = "product_id")
    private Long productId;

    /** DISCOUNT_VOUCHER only. */
    @Column(name = "discount_amount", precision = 12, scale = 2)
    private BigDecimal discountAmount;

    /** Set on insert; afterwards only through the repository's atomic updates. */
    @Column(name = "stock", updatable = false)
    private Integer stock;

    @Column(name = "voucher_valid_days", nullable = false)
    private int voucherValidDays = 30;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    @Column(name = "created_by", nullable = false, updatable = false)
    private Long createdBy;
}
