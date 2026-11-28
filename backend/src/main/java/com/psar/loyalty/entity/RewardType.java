package com.psar.loyalty.entity;

/**
 * FREE_PRODUCT: one unit of {@code product_id} free (it must be in the cart). DISCOUNT_VOUCHER:
 * {@code discount_amount} off the products. FREE_DELIVERY: the delivery fee becomes 0.
 */
public enum RewardType {
    FREE_PRODUCT,
    DISCOUNT_VOUCHER,
    FREE_DELIVERY
}
