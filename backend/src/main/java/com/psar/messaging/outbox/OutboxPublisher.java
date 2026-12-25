package com.psar.messaging.outbox;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.psar.messaging.event.DomainEvent;
import com.psar.messaging.event.EventEnvelope;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/** Joins the producer's transaction. The relay, never the request thread, contacts RabbitMQ. */
@Service
@RequiredArgsConstructor
public class OutboxPublisher {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final Clock clock;

    @Transactional(propagation = Propagation.MANDATORY)
    public EventEnvelope publish(DomainEvent event) {
        var envelope = new EventEnvelope(UUID.randomUUID(), event.routingKey(), EventEnvelope.VERSION,
                event.route().payloadType().getSimpleName(), event.payload().id(),
                clock.instant().truncatedTo(ChronoUnit.MICROS), mapper.valueToTree(event.payload()));
        OffsetDateTime now = envelope.occurredAt().atOffset(ZoneOffset.UTC);
        jdbc.update("""
                INSERT INTO outbox_events
                (id, aggregate_type, aggregate_id, event_type, schema_version, payload, created_at, next_attempt_at)
                VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb), ?, ?)
                """, envelope.eventId(), envelope.aggregateType(), envelope.aggregateId(), envelope.routingKey(),
                envelope.schemaVersion(), envelope.payload().toString(), now, now);
        return envelope;
    }
}
