package com.psar.order.dto.response;

import com.psar.order.entity.DeliveryType;
import com.psar.order.entity.OrderStatus;
import com.psar.order.entity.PaymentMethod;
import com.psar.payment.dto.response.CustomerPaymentResponse;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The order checkout just placed. {@code expiresAt} is set for KHQR orders (pay within 15 minutes), null for COD.
 * {@code payment} carries the KHQR string to scan straight away (null for COD).
 */
public record CheckoutResponse(
        UUID publicId,
        String orderNo,
        OrderStatus status,
        PaymentMethod paymentMethod,
        DeliveryType deliveryType,
        String deliveryCompanyName,
        List<Line> items,
        BigDecimal subtotal,
        BigDecimal productDiscount,
        BigDecimal orderDiscount,
        BigDecimal rewardDiscount,
        BigDecimal deliveryFee,
        BigDecimal totalAmount,
        Instant expiresAt,
        Instant createdAt,
        CustomerPaymentResponse payment
) {
    public CheckoutResponse {
        items = List.copyOf(items);
    }

    /** A snapshot line: name and price as they were at checkout. */
    @Schema(name = "CheckoutLine")
    public record Line(UUID productPublicId, String productName, String sku, int quantity, int freeQuantity,
                       BigDecimal unitPrice, BigDecimal discountAmount, BigDecimal lineTotal) {
    }
}
