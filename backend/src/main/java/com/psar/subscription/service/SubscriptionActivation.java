package com.psar.subscription.service;

import com.psar.subscription.entity.SubscriptionStatus;
import com.psar.subscription.entity.UserSubscription;
import com.psar.subscription.repository.UserSubscriptionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * A subscription's payment was confirmed: the period becomes ACTIVE, in the confirming transaction (called by
 * {@code SubscriptionPaymentListener}). Rules: task/task8.md "Subscription rules / paid".
 * <p>
 * <b>Step 0 version</b>: a PENDING period starts at max(paidAt, end of the customer's last ACTIVE period), so an
 * early renewal stacks and never hits the no-overlap constraint; anything else is left alone. Agent B adds:
 * {@code lockAllForUser} first (two activations of one customer one after the other), a period CANCELLED as
 * unpaid (no {@code cancelled_by}) is activated too (clear its {@code cancelled_at}: the CHECK allows it only on
 * CANCELLED rows), and {@code SubscriptionActivatedEvent}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SubscriptionActivation {

    private final UserSubscriptionRepository subscriptionRepository;

    @Transactional(propagation = Propagation.MANDATORY)
    public void activate(Long subscriptionId, Long paymentId, Instant paidAt) {
        UserSubscription subscription = subscriptionRepository.lockById(subscriptionId).orElse(null);
        if (subscription == null || subscription.getStatus() != SubscriptionStatus.PENDING) {
            log.warn("Payment {} confirmed but subscription {} is not PENDING ({}); left alone", paymentId,
                    subscriptionId, subscription == null ? "missing" : subscription.getStatus());
            return;
        }
        Instant start = subscriptionRepository.lastActiveEnd(subscription.getUserId())
                .filter(end -> end.isAfter(paidAt))
                .orElse(paidAt);
        subscription.setStatus(SubscriptionStatus.ACTIVE);
        subscription.setStartDate(start);
        subscription.setEndDate(UserSubscription.endFor(start, subscription.getDurationMonths()));
        subscription.setPaidAt(paidAt);
        subscription.setExpiresAt(null);
        subscriptionRepository.save(subscription);
        log.info("Subscription {} active until {}", subscription.getPublicId(), subscription.getEndDate());
    }
}
