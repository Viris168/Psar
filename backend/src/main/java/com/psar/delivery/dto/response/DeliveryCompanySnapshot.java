package com.psar.delivery.dto.response;

import java.math.BigDecimal;

/**
 * What checkout needs from a delivery company. {@code trackingUrl} contains {@code {tracking_no}}.
 * Internal (other modules only): {@code id} is the internal id, so never return this from an endpoint.
 */
public record DeliveryCompanySnapshot(
        Long id,
        String name,
        BigDecimal baseFee,
        String trackingUrl,
        boolean active
) {
}
