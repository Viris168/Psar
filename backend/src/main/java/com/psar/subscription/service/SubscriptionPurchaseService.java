package com.psar.subscription.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.UUID;

/**
 * Buying a plan and the unpaid purchase's end. Rules: task/task8.md "Subscription rules" (buy, unpaid).
 * <p>
 * <b>Step 0</b>: signatures only — Agent A builds the bodies and may change these signatures (nobody else calls
 * them; fixtures create rows directly).
 */
@Service
@RequiredArgsConstructor
public class SubscriptionPurchaseService {

    /**
     * Active plan → PENDING period with snapshots, {@code expires_at = now + 15 min}, and its KHQR payment
     * ({@code PaymentService.createForSubscription}), in one transaction. 409 SUBSCRIPTION_PENDING if one is
     * already waiting; 422 PLAN_INACTIVE; 404 unknown plan.
     *
     * @return the new subscription's public id
     */
    public UUID buy(Long userId, UUID planPublicId, Instant now) {
        throw new UnsupportedOperationException("Agent A");
    }

    /** My PENDING purchase → CANCELLED and its payment CANCELLED; otherwise 409 SUBSCRIPTION_NOT_CANCELLABLE. */
    public void cancelUnpaid(Long userId, UUID publicId, Instant now) {
        throw new UnsupportedOperationException("Agent A");
    }

    /**
     * The unpaid-expiry job, one subscription per transaction: lock it; still PENDING and past {@code expires_at}
     * → CANCELLED + {@code PaymentService.cancelPendingForSubscription}. A payment confirmed meanwhile wins.
     *
     * @return whether it was cancelled
     */
    public boolean expireUnpaid(Long subscriptionId, Instant now) {
        throw new UnsupportedOperationException("Agent A");
    }
}
