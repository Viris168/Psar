package com.psar.loyalty.dto.response;

import java.math.BigDecimal;
import java.time.Instant;

/** A point rule, identified by its (unique) {@code minAmount}. */
public record PointRuleResponse(
        BigDecimal minAmount,
        int points,
        int memberPoints,
        boolean active,
        Instant createdAt,
        Instant updatedAt
) {
}
