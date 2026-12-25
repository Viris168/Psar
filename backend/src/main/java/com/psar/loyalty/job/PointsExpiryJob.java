package com.psar.loyalty.job;

import com.psar.loyalty.repository.PointTransactionRepository;
import com.psar.loyalty.service.PointsLedger;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * Daily at 00:10 (shop time): points not spent one year after they were added expire. Finds the customers with
 * expired lots; each customer is expired in its own transaction ({@link PointsLedger#expire}), so one failure
 * doesn't stop the rest, and running it twice changes nothing (a lot with nothing left is skipped). ShedLock:
 * only one instance runs it.
 */
@Slf4j
@Component
@org.springframework.boot.autoconfigure.condition.ConditionalOnExpression(
        "!(${app.messaging.enabled:false} && ${app.messaging.jobs-enabled:false})")
public class PointsExpiryJob {

    private final PointTransactionRepository transactionRepository;
    private final PointsLedger ledger;
    private final TransactionTemplate transaction;
    private final Clock clock;

    public PointsExpiryJob(PointTransactionRepository transactionRepository, PointsLedger ledger,
                           PlatformTransactionManager transactionManager, Clock clock) {
        this.transactionRepository = transactionRepository;
        this.ledger = ledger;
        this.transaction = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    /** ShedLock only locks void methods, so the work with its count is in {@link #expirePoints()}. */
    @Scheduled(cron = "0 10 0 * * *", zone = "Asia/Phnom_Penh")
    @SchedulerLock(name = "PointsExpiryJob", lockAtMostFor = "PT30M", lockAtLeastFor = "PT1M")
    public void run() {
        expirePoints();
    }

    /** Returns how many points expired in all (tests call this directly; scheduling is off there). */
    public int expirePoints() {
        Instant now = clock.instant();
        List<Long> userIds = transactionRepository.findUserIdsWithExpiredLots(now);
        int expired = 0;
        for (Long userId : userIds) {
            try {
                Integer points = transaction.execute(status -> ledger.expire(userId, now));
                expired += points == null ? 0 : points;
            } catch (RuntimeException ex) {
                log.error("Could not expire points of user {}", userId, ex);
            }
        }
        if (expired > 0) {
            log.info("Expiry job expired {} point(s) of {} customer(s)", expired, userIds.size());
        }
        return expired;
    }
}
