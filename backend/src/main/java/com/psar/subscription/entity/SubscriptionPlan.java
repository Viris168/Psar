package com.psar.subscription.entity;

import com.psar.common.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.UUID;

/** A plan customers can buy (Monthly, Yearly). Bought periods keep their own copies of these fields. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "subscription_plans")
public class SubscriptionPlan extends BaseEntity {

    @Setter(AccessLevel.NONE)
    @Column(name = "public_id", nullable = false, unique = true, updatable = false)
    private UUID publicId = UUID.randomUUID();

    @Column(name = "name", nullable = false, unique = true, length = 100)
    private String name;

    /** 1 or 12. */
    @Column(name = "duration_months", nullable = false)
    private int durationMonths;

    @Column(name = "price", nullable = false, precision = 12, scale = 2)
    private BigDecimal price;

    @Column(name = "description")
    private String description;

    @Column(name = "free_city_delivery", nullable = false)
    private boolean freeCityDelivery = true;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    /** Null for the seeded plans. */
    @Column(name = "created_by", updatable = false)
    private Long createdBy;
}
