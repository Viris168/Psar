package com.psar.loyalty.job;

import com.psar.loyalty.service.RedemptionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Daily at 00:10 (Phnom Penh): AVAILABLE vouchers past {@code expires_at} → EXPIRED; the points spent on them are
 * not given back. One atomic UPDATE, so it is idempotent and can't race a checkout using the voucher (that one
 * needs {@code expires_at > now} too). ShedLock: only one instance runs it.
 */
@Slf4j
@Component
@org.springframework.boot.autoconfigure.condition.ConditionalOnExpression(
        "!(${app.messaging.enabled:false} && ${app.messaging.jobs-enabled:false})")
@RequiredArgsConstructor
public class VoucherExpiryJob {

    private final RedemptionService redemptionService;

    /** ShedLock only locks void methods, so the work with its count is in {@link #expireVouchers()}. */
    @Scheduled(cron = "0 10 0 * * *", zone = "Asia/Phnom_Penh")
    @SchedulerLock(name = "VoucherExpiryJob", lockAtMostFor = "PT10M", lockAtLeastFor = "PT10S")
    public void run() {
        expireVouchers();
    }

    /** Returns how many vouchers expired (tests call this directly; scheduling is off there). */
    public int expireVouchers() {
        int expired = redemptionService.expireOverdue();
        if (expired > 0) {
            log.info("Voucher expiry job expired {} voucher(s)", expired);
        }
        return expired;
    }
}
