package com.psar.loyalty.repository;

import com.psar.loyalty.entity.RedemptionStatus;
import com.psar.loyalty.entity.RewardRedemption;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

public interface RewardRedemptionRepository extends JpaRepository<RewardRedemption, Long> {

    /** {@code code} already normalised ({@link RewardRedemption#normaliseCode}). */
    Optional<RewardRedemption> findByVoucherCode(String code);

    boolean existsByVoucherCode(String code);

    Page<RewardRedemption> findAllByUserIdOrderByCreatedAtDescIdDesc(Long userId, Pageable pageable);

    Page<RewardRedemption> findAllByUserIdAndStatusOrderByCreatedAtDescIdDesc(Long userId, RedemptionStatus status,
                                                                             Pageable pageable);

    /**
     * Uses the voucher for this order if it is still AVAILABLE and not expired: 1 = used, 0 = someone (another
     * checkout, the expiry job) got there first. The row lock is held until checkout ends.
     */
    @Modifying(flushAutomatically = true)
    @Query(value = """
            UPDATE reward_redemptions SET status = 'USED', used_order_id = :orderId, updated_at = NOW()
            WHERE id = :id AND status = 'AVAILABLE' AND expires_at > :now
            """, nativeQuery = true)
    int markUsed(@Param("id") Long id, @Param("orderId") Long orderId, @Param("now") Instant now);

    /**
     * The order was cancelled / expired / refunded: its voucher is AVAILABLE again, or EXPIRED if its date has
     * passed. Returns 0 if the order used no voucher or it was already given back.
     */
    @Modifying(flushAutomatically = true)
    @Query(value = """
            UPDATE reward_redemptions
            SET status = CASE WHEN expires_at > :now THEN 'AVAILABLE' ELSE 'EXPIRED' END,
                used_order_id = NULL, updated_at = NOW()
            WHERE used_order_id = :orderId AND status = 'USED'
            """, nativeQuery = true)
    int giveBack(@Param("orderId") Long orderId, @Param("now") Instant now);

    // ---- Agent B: my vouchers, voucher expiry ---------------------------------------------------------

    /** The user's vouchers that can still be used: AVAILABLE and not past {@code expires_at}; newest first. */
    @Query("""
            SELECT r FROM RewardRedemption r
            WHERE r.userId = :userId AND r.status = com.psar.loyalty.entity.RedemptionStatus.AVAILABLE
              AND r.expiresAt > :now
            ORDER BY r.createdAt DESC, r.id DESC
            """)
    Page<RewardRedemption> findUsableByUserId(@Param("userId") Long userId, @Param("now") Instant now,
                                              Pageable pageable);

    /** EXPIRED ones, and AVAILABLE ones past {@code expires_at} the expiry job hasn't reached yet; newest first. */
    @Query("""
            SELECT r FROM RewardRedemption r
            WHERE r.userId = :userId
              AND (r.status = com.psar.loyalty.entity.RedemptionStatus.EXPIRED
                   OR (r.status = com.psar.loyalty.entity.RedemptionStatus.AVAILABLE AND r.expiresAt <= :now))
            ORDER BY r.createdAt DESC, r.id DESC
            """)
    Page<RewardRedemption> findExpiredByUserId(@Param("userId") Long userId, @Param("now") Instant now,
                                               Pageable pageable);

    /**
     * VoucherExpiryJob: every AVAILABLE voucher whose {@code expires_at} has passed → EXPIRED (USED ones are left
     * alone; a used voucher given back after its date becomes EXPIRED in {@link #giveBack}). Idempotent.
     */
    @Modifying(flushAutomatically = true)
    @Query(value = """
            UPDATE reward_redemptions SET status = 'EXPIRED', updated_at = NOW()
            WHERE status = 'AVAILABLE' AND expires_at <= :now
            """, nativeQuery = true)
    int expireOverdue(@Param("now") Instant now);
}
