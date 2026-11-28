package com.psar.order.dto.response;

import java.math.BigDecimal;

/**
 * The reward voucher an order used.
 *
 * @param rewardType     FREE_PRODUCT, DISCOUNT_VOUCHER or FREE_DELIVERY
 * @param discountAmount what it took off the products (the order's {@code rewardDiscount}); 0 for FREE_DELIVERY,
 *                       which made the delivery fee 0 instead
 * @param released       the order was cancelled / expired / refunded and the voucher given back
 */
public record OrderVoucherResponse(String code, String rewardName, String rewardType, BigDecimal discountAmount,
                                   boolean released) {
}
