package com.psar.subscription.job;

import com.psar.subscription.repository.UserSubscriptionRepository;
import com.psar.subscription.service.SubscriptionPurchaseService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * Every minute: subscription purchases still PENDING after {@code expires_at} → CANCELLED, payment CANCELLED.
 * Finds the ids, then each one runs in its own transaction and is re-checked under its row lock (subscription,
 * then payment), so a payment confirmed at the same moment wins and one failure doesn't stop the rest. A payment
 * that arrives after the cancel still activates the period. ShedLock: only one instance runs it.
 */
@Slf4j
@Component
@org.springframework.boot.autoconfigure.condition.ConditionalOnExpression(
        "!(${app.messaging.enabled:false} && ${app.messaging.jobs-enabled:false})")
@RequiredArgsConstructor
public class UnpaidSubscriptionExpiryJob {

    private final UserSubscriptionRepository subscriptionRepository;
    private final SubscriptionPurchaseService purchaseService;
    private final Clock clock;

    /** ShedLock only locks void methods, so the work with its count is in {@link #expireUnpaid()}. */
    @Scheduled(cron = "0 * * * * *")
    @SchedulerLock(name = "UnpaidSubscriptionExpiryJob", lockAtMostFor = "PT5M", lockAtLeastFor = "PT10S")
    public void run() {
        expireUnpaid();
    }

    /** Returns how many purchases were cancelled (tests call this directly; scheduling is off there). */
    public int expireUnpaid() {
        Instant now = clock.instant();
        List<Long> ids = subscriptionRepository.findPendingIdsExpiredBefore(now);
        int cancelled = 0;
        for (Long id : ids) {
            try {
                if (purchaseService.expireUnpaid(id, now)) {
                    cancelled++;
                }
            } catch (RuntimeException ex) {
                log.error("Could not expire unpaid subscription {}", id, ex);
            }
        }
        if (cancelled > 0) {
            log.info("Unpaid subscription expiry job cancelled {} purchase(s)", cancelled);
        }
        return cancelled;
    }
}
