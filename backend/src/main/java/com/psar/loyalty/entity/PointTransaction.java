package com.psar.loyalty.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * One signed change of a customer's points. Rows that add points are lots: {@code remaining} unspent points that
 * expire at {@code expiresAt}. Append-only: only {@link #take} changes a row (spending, expiry, refund).
 * Build rows with the factory methods; PointsLedger is the only code that writes them.
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "point_transactions")
public class PointTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private Long userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 20, updatable = false)
    private PointTransactionType type;

    @Column(name = "points", nullable = false, updatable = false)
    private int points;

    /** Lots only (points > 0): how many are still unspent. Null for rows that take points. */
    @Column(name = "remaining")
    private Integer remaining;

    @Column(name = "order_id", updatable = false)
    private Long orderId;

    @Column(name = "redemption_id", updatable = false)
    private Long redemptionId;

    @Column(name = "note", length = 500, updatable = false)
    private String note;

    /** Lots only: when the unspent rest expires. */
    @Column(name = "expires_at", updatable = false)
    private Instant expiresAt;

    /** The admin for ADJUST; null for the system. */
    @Column(name = "created_by", updatable = false)
    private Long createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** A lot of {@code points} (> 0) that expires at {@code expiresAt}: EARN or ADJUST. */
    public static PointTransaction lot(Long userId, PointTransactionType type, int points, Instant expiresAt,
                                       Long orderId, String note, Long createdBy, Instant now) {
        if (points <= 0) {
            throw new IllegalArgumentException("a lot adds points");
        }
        PointTransaction row = base(userId, type, points, now);
        row.remaining = points;
        row.expiresAt = expiresAt;
        row.orderId = orderId;
        row.note = note;
        row.createdBy = createdBy;
        return row;
    }

    /** A row that takes {@code points} (≥ 0) away: REDEEM, EXPIRE, REFUND or ADJUST. Stored negative. */
    public static PointTransaction debit(Long userId, PointTransactionType type, int points, Long orderId,
                                         Long redemptionId, String note, Long createdBy, Instant now) {
        if (points < 0) {
            throw new IllegalArgumentException("pass the number of points taken, not negative");
        }
        PointTransaction row = base(userId, type, -points, now);
        row.orderId = orderId;
        row.redemptionId = redemptionId;
        row.note = note;
        row.createdBy = createdBy;
        return row;
    }

    /** Takes up to {@code wanted} unspent points from this lot; returns how many it took. */
    public int take(int wanted) {
        if (remaining == null) {
            throw new IllegalStateException("not a lot");
        }
        int taken = Math.min(remaining, Math.max(wanted, 0));
        remaining -= taken;
        return taken;
    }

    public boolean isLot() {
        return remaining != null;
    }

    private static PointTransaction base(Long userId, PointTransactionType type, int points, Instant now) {
        PointTransaction row = new PointTransaction();
        row.userId = userId;
        row.type = type;
        row.points = points;
        row.createdAt = now;
        return row;
    }
}
