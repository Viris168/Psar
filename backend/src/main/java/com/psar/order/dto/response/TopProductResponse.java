package com.psar.order.dto.response;

import java.util.UUID;

public record TopProductResponse(UUID productId, String name, long unitsSold) {}
