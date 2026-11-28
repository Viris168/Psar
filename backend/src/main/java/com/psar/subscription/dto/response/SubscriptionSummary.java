package com.psar.subscription.dto.response;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * A subscription period for other modules (payments). {@code id} / {@code userId} are internal: never put this
 * record in an API response. {@code status} is the enum's name.
 */
public record SubscriptionSummary(Long id, UUID publicId, Long userId, String status, BigDecimal pricePaid) {
}
