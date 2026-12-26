package com.psar.ai.service.tool;

import java.util.Objects;
import java.util.UUID;

/** Server-only identity. Pass the ID across threads and resolve again at each access. */
public record Actor(long userId, Role role) {
    public enum Role { ADMIN, MANAGER, STAFF, CUSTOMER }

    public Actor {
        if (userId <= 0) throw new IllegalArgumentException("Invalid actor");
        Objects.requireNonNull(role);
    }

    public interface Resolver {
        Actor requireActive(long userId);
    }

    public record Turn(long userId, UUID conversationId, UUID clientMessageId) {}

    public enum Capability {
        PRODUCTS, PROMOTIONS, PUBLIC_POLICY, OWN_ORDERS, POINTS, SUBSCRIPTION,
        LOW_STOCK, SALES, PURCHASE_PROPOSAL, MANAGE_DOCUMENTS, INTERNAL_POLICY
    }

    public boolean allows(Capability capability) {
        return switch (capability) {
            case PRODUCTS, PROMOTIONS, PUBLIC_POLICY -> true;
            case OWN_ORDERS, POINTS, SUBSCRIPTION -> role == Role.CUSTOMER;
            case LOW_STOCK, SALES, PURCHASE_PROPOSAL -> role == Role.MANAGER || role == Role.ADMIN;
            case MANAGE_DOCUMENTS -> role == Role.ADMIN;
            case INTERNAL_POLICY -> false;
        };
    }
}
