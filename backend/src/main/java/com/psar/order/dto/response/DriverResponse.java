package com.psar.order.dto.response;

import java.util.UUID;

/** A driver staff can assign to a CITY order, with how many orders are out for delivery with them now. */
public record DriverResponse(UUID publicId, String fullName, String phone, long ordersOutForDelivery) {
}
