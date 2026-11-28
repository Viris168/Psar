package com.psar.loyalty.entity;

import com.psar.common.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

/**
 * An order whose (total − delivery fee) is strictly greater than {@code minAmount} earns {@code points}
 * ({@code memberPoints} for a member order, Phase 8). Only the highest matching active rule applies.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "point_rules")
public class PointRule extends BaseEntity {

    @Column(name = "min_amount", nullable = false, unique = true, precision = 12, scale = 2)
    private BigDecimal minAmount;

    @Column(name = "points", nullable = false)
    private int points;

    @Column(name = "member_points", nullable = false)
    private int memberPoints;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;
}
