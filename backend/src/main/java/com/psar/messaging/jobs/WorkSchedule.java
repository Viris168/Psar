package com.psar.messaging.jobs;

import com.psar.messaging.event.Route;
import com.psar.messaging.outbox.JobDispatcher;
import com.psar.payment.job.PaymentCheckJob;
import lombok.RequiredArgsConstructor;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;

import static com.psar.messaging.event.Route.*;

/**
 * Re-scan the latest due slot every minute. Bounded pages exclude previously enqueued targets and
 * still-outstanding work, so the next tick resumes a large or interrupted scan without an offset.
 */
@QueuedJobs
@RequiredArgsConstructor
public class WorkSchedule {
    static final ZoneId SHOP = ZoneId.of("Asia/Phnom_Penh");
    private final Clock clock;
    private final JdbcTemplate jdbc;
    private final JobDispatcher jobs;
    private final PaymentCheckJob payments;
    private final PaymentBudget budget;

    @Scheduled(cron = "30 * * * * *")
    @SchedulerLock(name = "QueuedPaymentScan", lockAtMostFor = "PT5M", lockAtLeastFor = "PT10S")
    @Transactional
    public void paymentScan() {
        if (!budget.available()) return;
        Instant slot = clock.instant().truncatedTo(ChronoUnit.MINUTES);
        for (long id : payments.dueIds()) {
            if (!Boolean.TRUE.equals(jdbc.queryForObject("""
                    select exists(select 1 from job_occurrences where job_name=? and target_id=?
                    and completed_at is null)
                    """, Boolean.class, PAYMENT_CHECK.key(), id))) {
                jobs.enqueue(PAYMENT_CHECK, id, slot.toString(), slot);
            }
        }
    }

    @Scheduled(cron = "0 * * * * *")
    @SchedulerLock(name = "QueuedWorkScan", lockAtMostFor = "PT5M", lockAtLeastFor = "PT10S")
    @Transactional
    public void scan() {
        var now = clock.instant().atZone(SHOP);
        var minute = now.truncatedTo(ChronoUnit.MINUTES).toInstant();
        var hour = now.truncatedTo(ChronoUnit.HOURS).toInstant();
        var tenMinutes = minute.minus(now.getMinute() % 10, ChronoUnit.MINUTES);
        var expiry = latest(now, LocalTime.of(0, 5));
        var loyalty = latest(now, LocalTime.of(0, 10));
        page(ORDER_EXPIRY, minute, "select id from orders where status='PENDING_PAYMENT' and expires_at < ?", now);
        page(SUBSCRIPTION_UNPAID, minute, "select id from user_subscriptions where status='PENDING' and expires_at < ?", now);
        page(PROMOTION_SCAN, tenMinutes, """
                select id from promotions where is_active and broadcast_on_start and broadcast_at is null
                and start_date <= ? and end_date > ?
                """, tenMinutes, now.toInstant());
        page(SUBSCRIPTION_EXPIRY, expiry, """
                select distinct user_id as id from user_subscriptions where status='ACTIVE'
                and (end_date <= ? or (end_date <= ? and reminder_sent_at is null))
                """, expiry, expiry.plus(Duration.ofDays(3)));
        page(LOYALTY_EXPIRY, loyalty, """
                select distinct user_id as id from point_transactions where remaining > 0 and expires_at <= ?
                """, loyalty);
        // Target zero is reserved for the voucher sweep. Points target a specific user.
        jobs.enqueue(LOYALTY_EXPIRY, 0, loyalty.toString(), loyalty);
        var cleanup = latest(now, LocalTime.of(3, 0));
        page(TOKEN_CLEANUP, cleanup,
                "select distinct user_id as id from refresh_tokens where expires_at <= ?", cleanup);
        page(CART_SCAN, hour, """
                select c.id from carts c where c.last_activity_at <= ?
                and exists(select 1 from cart_items i where i.cart_id=c.id)
                """, hour.minus(Duration.ofDays(1)));
        page(DELIVERY_SCAN, hour, "select id from orders where status in ('OUT_FOR_DELIVERY','HANDED_TO_COURIER')");
        page(STOCK_SCAN, hour, "select id from products where is_active and quantity <= min_stock");
        var summary = latest(now, LocalTime.of(21, 0));
        var last = jdbc.queryForObject("select max(scheduled_at) from job_occurrences where job_name=?",
                java.sql.Timestamp.class, SUMMARY.key());
        Instant next = last == null ? summary : last.toInstant().plus(Duration.ofDays(1));
        for (int count = 0; count < 30 && !next.isAfter(summary); count++) {
            jobs.enqueue(SUMMARY, 0, next.toString(), next);
            next = next.plus(Duration.ofDays(1));
        }
    }

    static Instant latest(ZonedDateTime now, LocalTime time) {
        var slot = now.with(time);
        return (slot.isAfter(now) ? slot.minusDays(1) : slot).toInstant();
    }

    private void page(Route route, Instant slot, String query, Object... args) {
        Object[] params = java.util.Arrays.copyOf(args, args.length + 2);
        for (int i = 0; i < args.length; i++) {
            if (args[i] instanceof Instant t) params[i] = t.atOffset(ZoneOffset.UTC);
            if (args[i] instanceof ZonedDateTime t) params[i] = t.toOffsetDateTime();
        }
        params[args.length] = route.key();
        params[args.length + 1] = slot.toString();
        String sql = "select d.id from (" + query + """
                ) d where not exists (
                  select 1 from job_occurrences j where j.job_name=? and j.target_id=d.id
                    and (j.completed_at is null or j.occurrence_key=?)
                ) order by d.id limit 100
                """;
        for (long id : jdbc.queryForList(sql, Long.class, params)) {
            jobs.enqueue(route, id, slot.toString(), slot);
        }
    }
}
