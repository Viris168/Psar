package com.psar.subscription.service;

import com.psar.common.exception.NotFoundException;
import com.psar.subscription.dto.response.SubscriptionSummary;
import com.psar.subscription.entity.UserSubscription;
import com.psar.subscription.repository.UserSubscriptionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

/** Subscription lookups for other modules (the payment module), which can't use subscription entities. */
@Service
@RequiredArgsConstructor
public class SubscriptionLookupService {

    private final UserSubscriptionRepository subscriptionRepository;

    /** 404 if missing. */
    @Transactional(readOnly = true)
    public SubscriptionSummary summary(Long subscriptionId) {
        return toSummary(subscriptionRepository.findById(subscriptionId)
                .orElseThrow(() -> NotFoundException.of("Subscription")));
    }

    /**
     * Locks the subscription (SELECT … FOR UPDATE) for the rest of the caller's transaction and returns it fresh.
     * Payment confirmation calls this <b>before</b> locking the payment, the same order (subscription, then
     * payment) as cancelling or expiring an unpaid purchase, so they can't deadlock.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public SubscriptionSummary lockForPayment(Long subscriptionId) {
        return toSummary(subscriptionRepository.lockById(subscriptionId)
                .orElseThrow(() -> NotFoundException.of("Subscription")));
    }

    /** The user's own subscription by its public id; empty if missing or someone else's. */
    @Transactional(readOnly = true)
    public Optional<SubscriptionSummary> findMine(Long userId, UUID publicId) {
        return subscriptionRepository.findByPublicIdAndUserId(publicId, userId)
                .map(SubscriptionLookupService::toSummary);
    }

    private static SubscriptionSummary toSummary(UserSubscription s) {
        return new SubscriptionSummary(s.getId(), s.getPublicId(), s.getUserId(), s.getStatus().name(),
                s.getPricePaid());
    }
}
