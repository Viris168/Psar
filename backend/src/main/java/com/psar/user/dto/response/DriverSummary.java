package com.psar.user.dto.response;

import java.util.UUID;

/**
 * A driver for other modules (the order module adds how many orders are out with them).
 * {@code userId} is internal: never serialize this record in an API response.
 */
public record DriverSummary(Long userId, UUID publicId, String fullName, String phone) {
}
