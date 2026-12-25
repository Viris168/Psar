package com.psar.messaging.outbox;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

/** Each method commits independently. No transaction remains open across a publish. */
@Repository
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.messaging", name = "enabled", havingValue = "true")
class RelayStore {
    private final JdbcTemplate jdbc;
    private final Clock clock;

    record Claim(UUID id, UUID token, String type, int version, String aggregate, long reference,
                 OffsetDateTime created, String payload, int attempts) {}

    @Transactional
    public Optional<Claim> claim() {
        var now = clock.instant().atOffset(ZoneOffset.UTC);
        UUID token = UUID.randomUUID();
        return jdbc.query("""
                UPDATE outbox_events e SET claim_token=?, lease_until=?
                FROM (
                    SELECT id FROM outbox_events
                    WHERE status='PENDING' AND next_attempt_at <= ? AND (lease_until IS NULL OR lease_until <= ?)
                    ORDER BY next_attempt_at, created_at, id LIMIT 1 FOR UPDATE SKIP LOCKED
                ) due WHERE e.id=due.id
                RETURNING e.*
                """, (rs, row) -> new Claim(rs.getObject("id", UUID.class), token, rs.getString("event_type"),
                rs.getInt("schema_version"), rs.getString("aggregate_type"), rs.getLong("aggregate_id"),
                rs.getObject("created_at", OffsetDateTime.class), rs.getString("payload"), rs.getInt("attempts")),
                token, now.plusMinutes(1), now, now).stream().findFirst();
    }

    @Transactional
    public boolean finish(Claim claim, String error, boolean exhausted) {
        var now = clock.instant().atOffset(ZoneOffset.UTC);
        long delay = Math.min(900L, 5L << Math.min(claim.attempts(), 8));
        String state = error == null ? "SENT" : exhausted ? "FAILED" : "PENDING";
        return jdbc.update("""
                UPDATE outbox_events SET status=?, attempts=attempts+1, sent_at=?, last_error=?,
                    next_attempt_at=?, claim_token=NULL, lease_until=NULL
                WHERE id=? AND claim_token=? AND status='PENDING'
                """, state, error == null ? now : null, error, now.plusSeconds(delay),
                claim.id(), claim.token()) == 1;
    }
}
