package com.psar.loyalty.dto.response;

/**
 * The reward voucher an order used (for order detail responses).
 *
 * @param rewardType RewardType name: FREE_PRODUCT, DISCOUNT_VOUCHER, FREE_DELIVERY
 * @param released   the order was cancelled / expired / refunded and the voucher given back
 */
public record OrderVoucherView(String code, String rewardName, String rewardType, boolean released) {
}
