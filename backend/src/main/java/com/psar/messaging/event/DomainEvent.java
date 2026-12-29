package com.psar.messaging.event;

import java.util.Objects;

/** Only durable IDs cross the broker. Each route accepts exactly one kind of reference. */
public record DomainEvent(Route route, Reference payload) {
    public DomainEvent {
        Objects.requireNonNull(route);
        if (!route.payloadType().isInstance(payload) || payload.id() <= 0) {
            throw new IllegalArgumentException("Invalid reference for " + route.key());
        }
    }

    public String routingKey() {
        return route.key();
    }

    public sealed interface Reference {
        long id();
    }

    public record Order(long id) implements Reference {}
    public record History(long id) implements Reference {}
    public record Payment(long id) implements Reference {}
    public record PointsEntry(long id) implements Reference {}
    public record Product(long id) implements Reference {}
    public record Subscription(long id) implements Reference {}
    public record Broadcast(long id) implements Reference {}
    public record JobOccurrence(long id) implements Reference {}
    public record MemoryJob(long id) implements Reference {}
    public record DocumentVersion(long id) implements Reference {}
    public record Delivery(long id) implements Reference {}
}
