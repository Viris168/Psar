package com.psar.subscription.service;

import com.psar.subscription.entity.SubscriptionStatus;
import com.psar.subscription.entity.UserSubscription;
import com.psar.subscription.event.SubscriptionActivatedEvent;
import com.psar.subscription.repository.UserSubscriptionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * A subscription's payment was confirmed: the period becomes ACTIVE, in the confirming transaction (called by
 * {@code SubscriptionPaymentListener}). Rules: task/task8.md "Subscription rules / paid".
 * <ul>
 *   <li>activations of one customer run one after the other ({@code lockActivationsOf}), so two payments
 *       confirmed at the same time can't both stack on the same end date</li>
 *   <li>PENDING, or CANCELLED as unpaid (no {@code cancelled_by}: the 15 minutes passed or the customer
 *       cancelled, but they paid anyway) → ACTIVE from max(paidAt, end of the customer's last ACTIVE period)
 *       for {@code duration_months} calendar months; an early renewal stacks</li>
 *   <li>anything else (already ACTIVE, EXPIRED, cancelled by an admin) → logged and left alone</li>
 *   <li>publishes {@link SubscriptionActivatedEvent} (notification after commit)</li>
 * </ul>
 * Why not {@code lockAllForUser}: payment confirmation has already locked this period's row
 * ({@code SubscriptionLookupService.lockForPayment}), so two confirmations of one customer would each hold one
 * row and wait for the other's. The advisory lock is taken after that row lock by every activation, and
 * nothing that takes it waits for a subscription row afterwards.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SubscriptionActivation {

    private final UserSubscriptionRepository subscriptionRepository;
    private final ApplicationEventPublisher events;

    @Transactional(propagation = Propagation.MANDATORY)
    public void activate(Long subscriptionId, Long paymentId, Instant paidAt) {
        UserSubscription subscription = subscriptionRepository.lockById(subscriptionId).orElse(null);
        if (subscription == null) {
            log.warn("Payment {} confirmed but subscription {} is missing", paymentId, subscriptionId);
            return;
        }
        subscriptionRepository.lockActivationsOf(subscription.getUserId());
        if (!payable(subscription)) {
            log.warn("Payment {} confirmed but subscription {} is {}{}; left alone", paymentId,
                    subscription.getPublicId(), subscription.getStatus(),
                    subscription.getCancelledBy() == null ? "" : " (cancelled by an admin)");
            return;
        }
        // read after the lock: a period another payment activated just before is already committed and counted
        Instant start = subscriptionRepository.lastActiveEnd(subscription.getUserId())
                .filter(end -> end.isAfter(paidAt))
                .orElse(paidAt);
        boolean late = subscription.getStatus() == SubscriptionStatus.CANCELLED;
        subscription.setStatus(SubscriptionStatus.ACTIVE);
        subscription.setStartDate(start);
        subscription.setEndDate(UserSubscription.endFor(start, subscription.getDurationMonths()));
        subscription.setPaidAt(paidAt);
        subscription.setExpiresAt(null);
        subscription.setCancelledAt(null); // only CANCELLED rows may have it (CHECK)
        subscription.setCancelReason(null);
        subscriptionRepository.saveAndFlush(subscription);
        events.publishEvent(new SubscriptionActivatedEvent(subscription.getUserId(), subscription.getId()));
        log.info("Subscription {} active {} → {}{}", subscription.getPublicId(), start, subscription.getEndDate(),
                late ? " (paid after it was cancelled as unpaid)" : "");
    }

    /** Waiting for its payment, or cancelled only because it wasn't paid (an admin cancel is final). */
    private static boolean payable(UserSubscription subscription) {
        return subscription.getStatus() == SubscriptionStatus.PENDING
                || (subscription.getStatus() == SubscriptionStatus.CANCELLED && subscription.getCancelledBy() == null);
    }
}
