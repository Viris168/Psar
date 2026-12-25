package com.psar.messaging.jobs;

import com.psar.payment.config.PaymentProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.ZoneOffset;

/** Commit one durable slot before each external call. No transaction or lock spans provider I/O. */
@QueuedJobs
@RequiredArgsConstructor
public class PaymentBudget {
    private final JdbcTemplate jdbc;
    private final PaymentProperties settings;
    private final Clock clock;

    public boolean available() {
        int limit = settings.bakong().dailyLimit();
        return limit <= 0 || jdbc.queryForObject("""
                select count(*) from job_occurrences where job_name='bakong.budget' and occurrence_key=?
                """, Long.class, clock.instant().atZone(WorkSchedule.SHOP).toLocalDate().toString()) < limit;
    }

    @Transactional
    public boolean reserve(long occurrenceId) {
        var now = clock.instant().atOffset(ZoneOffset.UTC);
        String day = now.atZoneSameInstant(WorkSchedule.SHOP).toLocalDate().toString();
        // Serialize the short count-and-insert across replicas. A replay cannot spend the same slot twice.
        jdbc.queryForList("select pg_advisory_xact_lock(hashtext('psar:bakong:budget'))");
        if (!available()) return false;
        return jdbc.update("""
                insert into job_occurrences(job_name,target_id,occurrence_key,scheduled_at,completed_at)
                values ('bakong.budget',?,?,?,?) on conflict do nothing
                """, occurrenceId, day, now, now) == 1;
    }
}
