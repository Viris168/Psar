package com.psar.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.psar.messaging.event.EventEnvelope;
import com.psar.notification.service.TelegramSender;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

public record MessagingFixtures(JdbcTemplate jdbc, ObjectMapper mapper) {
    public EventEnvelope capture(UUID id) {
        return jdbc.queryForObject("""
                SELECT id, event_type, schema_version, aggregate_type, aggregate_id, created_at, payload
                FROM outbox_events WHERE id = ?
                """, (rs, row) -> new EventEnvelope(rs.getObject(1, UUID.class), rs.getString(2), rs.getInt(3),
                rs.getString(4), rs.getLong(5), rs.getTimestamp(6).toInstant(),
                parse(rs.getString(7))), id);
    }

    private com.fasterxml.jackson.databind.JsonNode parse(String json) {
        try {
            return mapper.readTree(json);
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            throw new IllegalArgumentException(ex);
        }
    }

    public void deliverTwice(UUID id, Consumer<EventEnvelope> handler) {
        handler.accept(capture(id));
        handler.accept(capture(id));
    }

    public static class FakeTelegramSender implements TelegramSender {
        private final List<Long> sent = new CopyOnWriteArrayList<>();

        @Override
        public void send(long deliveryId) {
            sent.add(deliveryId);
        }

        public List<Long> sent() {
            return List.copyOf(sent);
        }
    }
}
