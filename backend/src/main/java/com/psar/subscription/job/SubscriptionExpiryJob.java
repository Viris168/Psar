package com.psar.subscription.job;

import com.psar.subscription.repository.UserSubscriptionRepository;
import com.psar.subscription.service.SubscriptionExpiryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Daily at 00:05 (Phnom Penh): ended ACTIVE periods → EXPIRED, and a SUBSCRIPTION_EXPIRING reminder to every
 * customer whose membership ends within 3 days with nothing stacked after it (once per period,
 * {@code reminder_sent_at}). Membership itself is decided by the dates, so a late run never gives anyone extra
 * benefits. Finds the customers, then each one in its own transaction
 * ({@link SubscriptionExpiryService#expireAndRemind}): one failure doesn't stop the rest. ShedLock: only one
 * instance runs it.
 */
@Slf4j
@Component
@org.springframework.boot.autoconfigure.condition.ConditionalOnExpression(
        "!(${app.messaging.enabled:false} && ${app.messaging.jobs-enabled:false})")
@RequiredArgsConstructor
public class SubscriptionExpiryJob {

    private final UserSubscriptionRepository subscriptionRepository;
    private final SubscriptionExpiryService expiryService;
    private final Clock clock;

    /** ShedLock only locks void methods, so the work with its counts is in {@link #expireAndRemind()}. */
    @Scheduled(cron = "0 5 0 * * *", zone = "Asia/Phnom_Penh")
    @SchedulerLock(name = "SubscriptionExpiryJob", lockAtMostFor = "PT30M", lockAtLeastFor = "PT1M")
    public void run() {
        expireAndRemind();
    }

    /** Runs once now (tests call this directly; scheduling is off there). */
    public Summary expireAndRemind() {
        Instant now = clock.instant();
        Set<Long> userIds = new LinkedHashSet<>(subscriptionRepository.findUserIdsWithEndedPeriods(now));
        userIds.addAll(subscriptionRepository.findUserIdsDueReminder(now,
                now.plus(SubscriptionExpiryService.REMINDER_BEFORE)));
        int expired = 0;
        int reminded = 0;
        for (Long userId : userIds) {
            try {
                SubscriptionExpiryService.Result result = expiryService.expireAndRemind(userId, now);
                expired += result.expired();
                reminded += result.reminded() ? 1 : 0;
            } catch (RuntimeException ex) {
                log.error("Subscription expiry failed for user {}", userId, ex);
            }
        }
        if (expired > 0 || reminded > 0) {
            log.info("Subscription expiry job: {} period(s) expired, {} reminder(s) sent", expired, reminded);
        }
        return new Summary(expired, reminded);
    }

    /** Totals of one run. */
    public record Summary(int expired, int reminded) {
    }
}
