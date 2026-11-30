package com.psar.order.dto.response;

import com.psar.order.entity.DeliveryType;
import com.psar.order.entity.PaymentMethod;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * What the current cart would cost at checkout. Amounts are USD, scale 2. {@code deliveryCompanyName} is null for
 * CITY. {@code rewardDiscount} is the reward voucher's discount (a FREE_DELIVERY voucher makes
 * {@code deliveryFee} 0 instead).
 *
 * @param promotions the promotions that took something off (an item one summed over its lines; FREE_DELIVERY
 *                   with the waived fee)
 * @param coupon     null if no code was entered; otherwise whether it applies and, if not, why (a coupon that
 *                   can't be used is explained here, not an error; checkout rejects it with 422)
 * @param voucher    null if no voucher code was entered; otherwise whether it applies and, if not, why (checkout
 *                   rejects one that doesn't with 422 VOUCHER_INVALID)
 * @param member     the customer's membership and the free member delivery on this order
 */
public record CheckoutQuoteResponse(
        List<Line> lines,
        BigDecimal subtotal,
        BigDecimal productDiscount,
        BigDecimal orderDiscount,
        BigDecimal rewardDiscount,
        BigDecimal deliveryFee,
        BigDecimal total,
        DeliveryType deliveryType,
        String deliveryCompanyName,
        PaymentMethod paymentMethod,
        List<AppliedPromotion> promotions,
        Coupon coupon,
        Voucher voucher,
        Member member
) {
    /**
     * The customer's membership at the time of the quote (never null; {@code member} false for non-members).
     *
     * @param planName     the current plan; null if not a member
     * @param memberUntil  when the membership ends (renewals included); null if not a member
     * @param freeDelivery the delivery fee is waived on this order for the member (plan with free city delivery
     *                     and a CITY address)
     * @param saving       the delivery fee waived for the member (0 if none)
     */
    public record Member(boolean member, String planName, Instant memberUntil, boolean freeDelivery,
                         BigDecimal saving) {
    }

    /**
     * {@code lineTotal} is before the discount; {@code freeQuantity} (buy X get Y) is part of {@code quantity};
     * {@code promotionName} is the item promotion used on this line, null if none.
     */
    @Schema(name = "CheckoutQuoteLine")
    public record Line(UUID productPublicId, String slug, String name, String nameKh, String unit, String imageUrl,
                       int quantity, int freeQuantity, BigDecimal unitPrice, BigDecimal discountAmount,
                       BigDecimal lineTotal, String promotionName) {
    }

    /** @param level "ITEM" or "ORDER" */
    public record AppliedPromotion(String name, String level, BigDecimal discountAmount) {
    }

    /** @param reason why it doesn't apply; null when {@code applied} */
    public record Coupon(String code, boolean applied, String reason) {
    }

    /**
     * @param rewardName the voucher's reward; null if the code was not found (or isn't usable)
     * @param reason     why it doesn't apply; null when {@code applied}
     */
    public record Voucher(String code, String rewardName, boolean applied, String reason) {
    }
}
