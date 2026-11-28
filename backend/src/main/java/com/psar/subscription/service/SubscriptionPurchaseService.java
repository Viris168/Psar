package com.psar.subscription.service;

import com.psar.common.exception.BusinessRuleException;
import com.psar.common.exception.ConflictException;
import com.psar.common.exception.ErrorCode;
import com.psar.common.exception.NotFoundException;
import com.psar.payment.dto.response.CustomerPaymentResponse;
import com.psar.payment.dto.response.PaymentView;
import com.psar.payment.service.PaymentService;
import com.psar.subscription.dto.response.SubscriptionResponse;
import com.psar.subscription.entity.SubscriptionPlan;
import com.psar.subscription.entity.SubscriptionStatus;
import com.psar.subscription.entity.UserSubscription;
import com.psar.subscription.mapper.MySubscriptionMapper;
import com.psar.subscription.repository.SubscriptionPlanRepository;
import com.psar.subscription.repository.UserSubscriptionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * Buying a plan and the unpaid purchase's end. Rules: task/task8.md "Subscription rules" (buy, unpaid).
 * <p>
 * Locking order is always the subscription, then its payment — the same as payment confirmation
 * ({@code SubscriptionLookupService.lockForPayment}), so a payment arriving while a purchase is cancelled or
 * expired can't deadlock: whoever locks the row first wins, and a payment confirmed after the cancel still
 * activates the period (subscription payments are never LATE).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SubscriptionPurchaseService {

    /** How long the customer has to pay the KHQR. */
    static final Duration PAYMENT_WINDOW = Duration.ofMinutes(15);
    /** The partial unique index "one PENDING per customer" (V8). */
    private static final String ONE_PENDING_INDEX = "uq_user_subscriptions_one_pending";

    private final SubscriptionPlanRepository planRepository;
    private final UserSubscriptionRepository subscriptionRepository;
    private final PaymentService paymentService;
    private final MySubscriptionMapper subscriptionMapper;
    private final Clock clock;

    /**
     * Active plan → PENDING period with snapshots, {@code expires_at = now + 15 min}, and its KHQR payment, in one
     * transaction. 404 unknown plan; 422 PLAN_INACTIVE; 409 SUBSCRIPTION_PENDING if one is already waiting (the
     * partial unique index decides when two buys race). Buying while a member is fine: it starts when the current
     * membership ends.
     */
    @Transactional
    public SubscriptionResponse buy(Long userId, UUID planPublicId) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        SubscriptionPlan plan = planRepository.findByPublicId(planPublicId)
                .orElseThrow(() -> NotFoundException.of("Subscription plan"));
        if (!plan.isActive()) {
            throw new BusinessRuleException(ErrorCode.PLAN_INACTIVE,
                    "The %s plan is no longer offered".formatted(plan.getName()));
        }
        if (subscriptionRepository.findByUserIdAndStatus(userId, SubscriptionStatus.PENDING).isPresent()) {
            throw alreadyPending();
        }
        UserSubscription subscription = insert(UserSubscription.pending(userId, plan, now.plus(PAYMENT_WINDOW)));
        PaymentView payment = paymentService.createForSubscription(subscription.getId(), subscription.reference(),
                subscription.getPricePaid(), subscription.getExpiresAt());
        log.info("Subscription {} ({}) bought by user {}, waiting for payment until {}",
                subscription.getPublicId(), plan.getName(), userId, subscription.getExpiresAt());
        return subscriptionMapper.toResponse(subscription, CustomerPaymentResponse.of(payment, now));
    }

    /**
     * My PENDING purchase → CANCELLED and its payment CANCELLED; 404 if not mine; anything else (paid, already
     * cancelled, expired) → 409 SUBSCRIPTION_NOT_CANCELLABLE.
     */
    @Transactional
    public SubscriptionResponse cancelUnpaid(Long userId, UUID publicId) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        Long id = subscriptionRepository.findIdByPublicIdAndUserId(publicId, userId)
                .orElseThrow(() -> NotFoundException.of("Subscription"));
        UserSubscription subscription = subscriptionRepository.lockById(id).orElseThrow();
        if (subscription.getStatus() != SubscriptionStatus.PENDING) {
            throw new ConflictException(ErrorCode.SUBSCRIPTION_NOT_CANCELLABLE,
                    "Only an unpaid purchase can be cancelled; this one is " + subscription.getStatus());
        }
        cancel(subscription, now);
        log.info("Subscription {} cancelled by its customer before paying", subscription.getPublicId());
        CustomerPaymentResponse payment = paymentService.findForSubscription(id)
                .map(view -> CustomerPaymentResponse.of(view, now))
                .orElse(null);
        return subscriptionMapper.toResponse(subscription, payment);
    }

    /**
     * The unpaid-expiry job, one subscription per transaction: lock it; still PENDING and past {@code expires_at}
     * → CANCELLED + its payment CANCELLED. A payment confirmed meanwhile wins (the row is no longer PENDING).
     *
     * @return whether it was cancelled
     */
    @Transactional
    public boolean expireUnpaid(Long subscriptionId, Instant now) {
        UserSubscription subscription = subscriptionRepository.lockById(subscriptionId).orElse(null);
        if (subscription == null || subscription.getStatus() != SubscriptionStatus.PENDING
                || subscription.getExpiresAt() == null || !subscription.getExpiresAt().isBefore(now)) {
            return false;
        }
        cancel(subscription, now.truncatedTo(ChronoUnit.MICROS));
        log.info("Subscription {} cancelled: not paid by {}", subscription.getPublicId(),
                subscription.getExpiresAt());
        return true;
    }

    /** Under the subscription's lock: the row first, then its payment (same order as confirmation). */
    private void cancel(UserSubscription subscription, Instant now) {
        subscription.setStatus(SubscriptionStatus.CANCELLED);
        subscription.setCancelledAt(now);
        subscriptionRepository.saveAndFlush(subscription);
        paymentService.cancelPendingForSubscription(subscription.getId());
    }

    /** Flushes now, so losing the race to a concurrent buy is a 409 SUBSCRIPTION_PENDING, not a generic 409. */
    private UserSubscription insert(UserSubscription subscription) {
        try {
            return subscriptionRepository.saveAndFlush(subscription);
        } catch (DataIntegrityViolationException ex) {
            if (ex.getCause() instanceof ConstraintViolationException cve
                    && ONE_PENDING_INDEX.equals(cve.getConstraintName())) {
                throw alreadyPending();
            }
            throw ex;
        }
    }

    private static ConflictException alreadyPending() {
        return new ConflictException(ErrorCode.SUBSCRIPTION_PENDING,
                "You already have an unpaid subscription purchase: pay it or cancel it first");
    }
}
