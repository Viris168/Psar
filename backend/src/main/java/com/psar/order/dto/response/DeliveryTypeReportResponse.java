package com.psar.order.dto.response;

import com.psar.order.entity.DeliveryType;

public record DeliveryTypeReportResponse(DeliveryType deliveryType, long deliveredOrders) {}
