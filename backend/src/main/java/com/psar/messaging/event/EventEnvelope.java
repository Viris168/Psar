package com.psar.messaging.event;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Wire format and outbox row projection. Validate before handing an event to a consumer. */
public record EventEnvelope(UUID eventId, String routingKey, int schemaVersion, String aggregateType,
                            long aggregateId, Instant occurredAt, JsonNode payload) {
    public static final int VERSION = 1;

    public EventEnvelope {
        Objects.requireNonNull(eventId);
        Objects.requireNonNull(occurredAt);
        if (schemaVersion != VERSION) {
            throw new IllegalArgumentException("Unsupported event schema version");
        }
        Route route = Route.forKey(routingKey);
        if (!route.payloadType().getSimpleName().equals(aggregateType) || aggregateId <= 0
                || payload == null || !payload.isObject() || payload.size() != 1
                || !payload.path("id").isIntegralNumber() || !payload.path("id").canConvertToLong()
                || payload.path("id").longValue() != aggregateId) {
            throw new IllegalArgumentException("Invalid event reference");
        }
        payload = payload.deepCopy();
    }

    @Override
    public JsonNode payload() {
        return payload.deepCopy();
    }

    public DomainEvent event(ObjectMapper mapper) {
        Route route = Route.forKey(routingKey);
        return new DomainEvent(route, mapper.convertValue(payload, route.payloadType()));
    }
}
