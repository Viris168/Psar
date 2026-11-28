package com.psar.loyalty.dto.response;

import java.math.BigDecimal;

/**
 * A voucher the customer can use on this checkout, as pricing needs it (the order module may not use loyalty
 * entities). Snapshotted from the reward when it was redeemed.
 *
 * @param type           RewardType name: FREE_PRODUCT, DISCOUNT_VOUCHER, FREE_DELIVERY
 * @param discountAmount DISCOUNT_VOUCHER only
 * @param productId      FREE_PRODUCT only (internal id)
 */
public record VoucherOffer(Long redemptionId, String code, String rewardName, String type,
                           BigDecimal discountAmount, Long productId) {
}
