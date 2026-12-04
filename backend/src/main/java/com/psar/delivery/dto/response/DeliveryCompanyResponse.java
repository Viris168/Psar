package com.psar.delivery.dto.response;

import java.math.BigDecimal;
import java.util.UUID;

public record DeliveryCompanyResponse(
        UUID publicId,
        String name,
        String logoUrl,
        String phone,
        String trackingUrl,
        BigDecimal baseFee,
        boolean active
) {
}
