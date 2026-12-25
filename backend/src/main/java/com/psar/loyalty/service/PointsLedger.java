package com.psar.loyalty.service;

import com.psar.loyalty.entity.PointTransaction;
import com.psar.loyalty.entity.PointTransactionType;
import com.psar.loyalty.event.PointsEarnedEvent;
import com.psar.loyalty.repository.PointRuleRepository;
import com.psar.loyalty.repository.PointTransactionRepository;
import com.psar.user.service.UserPointsService;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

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
    private final PointRuleRepository pointRuleRepository;
    private final ApplicationEventPublisher events;
    private final EntityManager entityManager;

    @Transactional(readOnly = true)
    public PointsEarnedEvent earnedEntry(long id) {
        var entry = transactionRepository.findById(id)
                .filter(row -> row.getType() == PointTransactionType.EARN).orElseThrow();
        return new PointsEarnedEvent(entry.getUserId(), entry.getOrderId(), entry.getPoints(), id);
    }

    /** Points expire one year (calendar, UTC) after they were added. */
    public static Instant lotExpiry(Instant now) {
        return now.atOffset(ZoneOffset.UTC).plusYears(1).toInstant();
    }

    /**
     * Called by OrderWorkflow when an order becomes DELIVERED, in that transaction: the highest active point rule
     * whose {@code min_amount} {@code amountForPoints} (total − delivery fee) is strictly greater than; member
     * points if {@code member}. Writes an EARN lot expiring at {@link #lotExpiry}, adds to the balance and
     * publishes {@code PointsEarnedEvent} when > 0. Once per order (a second call returns 0).
     *
     * @return points earned (0 if no rule matches)
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int earnForOrder(Long orderId, Long userId, BigDecimal amountForPoints, boolean member, Instant now) {
        if (transactionRepository.existsByOrderIdAndType(orderId, PointTransactionType.EARN)) {
            return 0;
        }
        int points = pointsFor(amountForPoints, member);
        if (points <= 0) {
            return 0;
        }
        userPointsService.change(userId, points);
        var entry = transactionRepository.save(PointTransaction.lot(userId, PointTransactionType.EARN, points, lotExpiry(now),
                orderId, null, null, now));
        events.publishEvent(new PointsEarnedEvent(userId, orderId, points, entry.getId()));
        return points;
    }

    /** What an order of {@code amountForPoints} earns under the active rules (0 when none is reached). */
    @Transactional(propagation = Propagation.SUPPORTS, readOnly = true)
    public int pointsFor(BigDecimal amountForPoints, boolean member) {
        if (amountForPoints == null) {
            return 0;
        }
        return pointRuleRepository.findAllByActiveTrueOrderByMinAmountDesc().stream()
                .filter(rule -> amountForPoints.compareTo(rule.getMinAmount()) > 0)
                .findFirst()
                .map(rule -> member ? rule.getMemberPoints() : rule.getPoints())
                .orElse(0);
    }

    /**
     * Called by OrderWorkflow when a delivered order becomes REFUNDED: takes the order's earned points back (its
     * own lot first, then FIFO), never below 0 (the rest is written in the REFUND row's note). Once per order;
     * an order that earned nothing writes nothing.
     *
     * @return points taken back
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int reverseForOrder(Long orderId, Instant now) {
        PointTransaction earn = transactionRepository.findByOrderIdAndType(orderId, PointTransactionType.EARN)
                .orElse(null);
        if (earn == null || transactionRepository.existsByOrderIdAndType(orderId, PointTransactionType.REFUND)) {
            return 0;
        }
        Long userId = earn.getUserId();
        int earned = earn.getPoints();
        lock(userId);
        // the lock waited for any spend in flight: re-read this lot (loaded before the lock), then the others
        entityManager.refresh(earn);
        List<PointTransaction> lots = transactionRepository.findOpenLots(userId);
        int taken = 0;
        for (PointTransaction lot : lots) {
            if (lot.getId().equals(earn.getId())) {
                taken += lot.take(earned);
            }
        }
        for (PointTransaction lot : lots) {
            if (taken == earned) {
                break;
            }
            if (!lot.getId().equals(earn.getId())) {
                taken += lot.take(earned - taken);
            }
        }
        if (taken > 0) {
            userPointsService.change(userId, -taken);
        }
        int missing = earned - taken;
        String note = missing == 0 ? null
                : "%d of the %d points earned were already spent; balance stopped at 0".formatted(missing, earned);
        transactionRepository.save(PointTransaction.debit(userId, PointTransactionType.REFUND, taken, orderId, null,
                note, null, now));
        return taken;
    }

    /**
     * Spends {@code points} (> 0) on a redemption: 409 INSUFFICIENT_POINTS if the balance is lower (nothing
     * changes). The lots that expire first lose their {@code remaining} first.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void spend(Long userId, int points, Long redemptionId, Instant now) {
        if (points <= 0) {
            throw new IllegalArgumentException("points must be positive");
        }
        userPointsService.change(userId, -points);
        takeFifo(userId, points);
        transactionRepository.save(PointTransaction.debit(userId, PointTransactionType.REDEEM, points, null,
                redemptionId, null, null, now));
    }

    /**
     * An admin adds ({@code delta} > 0: a lot expiring at {@link #lotExpiry}) or removes points (< 0: 409
     * INSUFFICIENT_POINTS below 0, spent FIFO like {@link #spend}).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void adjust(Long userId, int delta, String note, Long actorId, Instant now) {
        if (delta == 0) {
            throw new IllegalArgumentException("delta must not be 0");
        }
        userPointsService.change(userId, delta);
        if (delta > 0) {
            transactionRepository.save(PointTransaction.lot(userId, PointTransactionType.ADJUST, delta,
                    lotExpiry(now), null, note, actorId, now));
        } else {
            takeFifo(userId, -delta);
            transactionRepository.save(PointTransaction.debit(userId, PointTransactionType.ADJUST, -delta, null,
                    null, note, actorId, now));
        }
    }

    /**
     * PointsExpiryJob, one customer per transaction: every lot past its {@code expires_at} with points left →
     * one EXPIRE row of −remaining, remaining = 0. Idempotent (a lot with nothing left is skipped).
     *
     * @return points expired
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int expire(Long userId, Instant now) {
        lock(userId);
        List<PointTransaction> lots = transactionRepository.findExpiredLots(userId, now);
        int total = lots.stream().mapToInt(PointTransaction::getRemaining).sum();
        if (total == 0) {
            return 0;
        }
        userPointsService.change(userId, -total);
        for (PointTransaction lot : lots) {
            int taken = lot.take(lot.getRemaining());
            transactionRepository.save(PointTransaction.debit(userId, PointTransactionType.EXPIRE, taken, null,
                    null, null, null, now));
        }
        return total;
    }

    /**
     * Locks the customer's profile row until the transaction ends (the same lock every balance change takes), so
     * the lots read next can't be changed by another spend in the meantime.
     */
    private void lock(Long userId) {
        userPointsService.change(userId, 0);
    }

    /** Lowers the lots' {@code remaining}, oldest expiry first. Call after the balance change (which locks). */
    private void takeFifo(Long userId, int points) {
        int left = points;
        for (PointTransaction lot : transactionRepository.findOpenLots(userId)) {
            if (left == 0) {
                break;
            }
            left -= lot.take(left);
        }
    }
}
