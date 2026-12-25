package com.psar.messaging.outbox;

import com.psar.messaging.event.DomainEvent;
import com.psar.messaging.event.Route;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.Assert;

import java.time.Instant;
import java.time.ZoneOffset;

@Service
@RequiredArgsConstructor
public class JobDispatcher {
    private final JdbcTemplate jdbc;
    private final OutboxPublisher publisher;

    /** Use a stable business occurrence (e.g. local date), not the current scan time. Target 0 is global. */
    @Transactional
    public boolean enqueue(Route job, long targetId, String occurrenceKey, Instant scheduledAt) {
        Assert.isTrue(job.payloadType() == DomainEvent.JobOccurrence.class, "Expected a scheduled job");
        Assert.isTrue(targetId >= 0, "Invalid target");
        Assert.hasText(occurrenceKey, "Occurrence key required");
        var ids = jdbc.queryForList("""
                INSERT INTO job_occurrences (job_name, target_id, occurrence_key, scheduled_at)
                VALUES (?, ?, ?, ?) ON CONFLICT (job_name, target_id, occurrence_key) DO NOTHING
                RETURNING id
                """, Long.class, job.key(), targetId, occurrenceKey, scheduledAt.atOffset(ZoneOffset.UTC));
        if (ids.isEmpty()) {
            return false;
        }
        publisher.publish(new DomainEvent(job, new DomainEvent.JobOccurrence(ids.getFirst())));
        return true;
    }
}
