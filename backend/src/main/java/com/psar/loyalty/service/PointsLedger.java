package com.psar.loyalty.service;

import com.psar.loyalty.entity.PointTransaction;
import com.psar.loyalty.entity.PointTransactionType;
import com.psar.loyalty.repository.PointTransactionRepository;
import com.psar.user.service.UserPointsService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneOffset;

/**
 * The only writer of {@code point_transactions}. Every change is one ledger row plus
 * {@link UserPointsService#change} in the caller's transaction, so the balance always equals the ledger sum.
 * Rules: task/task7.md "Points rules".
 */
@Service
@RequiredArgsConstructor
public class PointsLedger {

    private final PointTransactionRepository transactionRepository;
    private final UserPointsService userPointsService;

    /** Points expire one year (calendar, UTC) after they were added. */
    public static Instant lotExpiry(Instant now) {
        return now.atOffset(ZoneOffset.UTC).plusYears(1).toInstant();
    }

    /**
     * Called by OrderWorkflow when an order becomes DELIVERED, in that transaction: the highest active point rule
     * whose {@code min_amount} {@code amountForPoints} (total − delivery fee) is strictly greater than; member
     * points if {@code member}. Writes an EARN lot expiring at {@link #lotExpiry}, adds to the balance and
     * publishes {@code PointsEarnedEvent} when > 0. Once per order (a second call returns 0).
     * <p>
     * Step 0 version: earns nothing. Agent A fills it in.
     *
     * @return points earned (0 if no rule matches)
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int earnForOrder(Long orderId, Long userId, BigDecimal amountForPoints, boolean member, Instant now) {
        return 0;
    }

    /**
     * Called by OrderWorkflow when a delivered order becomes REFUNDED: takes the order's earned points back (its
     * own lot first, then FIFO), never below 0 (the rest is written in the REFUND row's note). Once per order.
     * <p>
     * Step 0 version: does nothing. Agent A fills it in.
     *
     * @return points taken back
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int reverseForOrder(Long orderId, Instant now) {
        return 0;
    }

    /**
     * Spends {@code points} (> 0) on a redemption: 409 INSUFFICIENT_POINTS if the balance is lower (nothing
     * changes). Agent A adds FIFO: the lots that expire first lose their {@code remaining} first.
     * <p>
     * Step 0 version: works (balance + one REDEEM row) but doesn't touch the lots yet.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void spend(Long userId, int points, Long redemptionId, Instant now) {
        if (points <= 0) {
            throw new IllegalArgumentException("points must be positive");
        }
        userPointsService.change(userId, -points);
        transactionRepository.save(PointTransaction.debit(userId, PointTransactionType.REDEEM, points, null,
                redemptionId, null, null, now));
    }

    /**
     * An admin adds ({@code delta} > 0: a lot expiring at {@link #lotExpiry}) or removes points (< 0: 409
     * INSUFFICIENT_POINTS below 0). Agent A makes a negative adjustment spend FIFO like {@link #spend}.
     * <p>
     * Step 0 version: works, without touching the lots for a negative one.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void adjust(Long userId, int delta, String note, Long actorId, Instant now) {
        if (delta == 0) {
            throw new IllegalArgumentException("delta must not be 0");
        }
        userPointsService.change(userId, delta);
        transactionRepository.save(delta > 0
                ? PointTransaction.lot(userId, PointTransactionType.ADJUST, delta, lotExpiry(now), null, note,
                        actorId, now)
                : PointTransaction.debit(userId, PointTransactionType.ADJUST, -delta, null, null, note, actorId,
                        now));
    }
}
