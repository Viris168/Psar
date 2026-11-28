package com.psar.order.service.pricing;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * What {@link PricingCalculator#price} needs. Prices come from the database, never from the client.
 * {@code offers} are the promotions that can apply (automatic ones and at most one coupon), already filtered by
 * dates, limits and targets; pricing picks which ones are used. {@code voucher} is the customer's reward voucher
 * (null = none), already checked as theirs and usable; pricing decides what it takes off.
 * {@code memberFreeDelivery}: the customer is a member whose plan gives free city delivery and this is a CITY
 * order — the delivery fee is waived before the order slot (task/task8.md "Benefit rules").
 */
public record PricingInput(List<Line> lines, BigDecimal deliveryFee, List<Offer> offers, Voucher voucher,
                           boolean memberFreeDelivery) {

    public PricingInput {
        lines = List.copyOf(lines);
        offers = List.copyOf(offers);
        if (offers.stream().filter(Offer::coupon).count() > 1) {
            throw new IllegalArgumentException("at most one coupon per order");
        }
    }

    /** No promotions, no voucher, not a member. */
    public PricingInput(List<Line> lines, BigDecimal deliveryFee) {
        this(lines, deliveryFee, List.of(), null, false);
    }

    /** No voucher, not a member. */
    public PricingInput(List<Line> lines, BigDecimal deliveryFee, List<Offer> offers) {
        this(lines, deliveryFee, offers, null, false);
    }

    /** Not a member (or no free member delivery). */
    public PricingInput(List<Line> lines, BigDecimal deliveryFee, List<Offer> offers, Voucher voucher) {
        this(lines, deliveryFee, offers, voucher, false);
    }

    public enum VoucherType {
        DISCOUNT_VOUCHER,
        FREE_PRODUCT,
        FREE_DELIVERY
    }

    /**
     * One reward voucher (the third discount slot, after the order slot). Rules: task/task7.md "Voucher rules".
     *
     * @param discountAmount DISCOUNT_VOUCHER: dollars off the products; null otherwise
     * @param productId      FREE_PRODUCT: one unit of this line free; null otherwise
     */
    public record Voucher(Long id, VoucherType type, BigDecimal discountAmount, Long productId) {
        public Voucher {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(type, "type");
        }
    }

    public record Line(Long productId, int quantity, BigDecimal unitPrice) {
    }

    public enum OfferType {
        PERCENTAGE,
        FIXED_AMOUNT,
        BUY_X_GET_Y,
        FREE_DELIVERY
    }

    /** ITEM: applies per matching line (best one per line). ORDER: the one order-level slot. */
    public enum OfferLevel {
        ITEM,
        ORDER
    }

    /**
     * One promotion that may apply.
     *
     * @param value          PERCENTAGE: percent (e.g. 10.00); FIXED_AMOUNT: dollars off (per unit for ITEM,
     *                       once for ORDER); null for BUY_X_GET_Y and FREE_DELIVERY
     * @param maxDiscount    PERCENTAGE cap (per line for ITEM, per order for ORDER); null = no cap
     * @param buyQuantity    BUY_X_GET_Y: X
     * @param getQuantity    BUY_X_GET_Y: Y (every X+Y units of one line, Y are free)
     * @param minOrderAmount null = none. ORDER: subtotal after item discounts must be ≥ this; ITEM: the
     *                       subtotal before discounts must be ≥ this
     * @param productIds     ITEM: exactly the line product ids it applies to; empty for ORDER
     * @param coupon         the customer entered its code (wins the order slot; see PricingCalculator)
     * @param endsAt         tie-break: the one that ends first wins, then the lowest id
     */
    public record Offer(
            Long id,
            String name,
            OfferType type,
            OfferLevel level,
            BigDecimal value,
            BigDecimal maxDiscount,
            Integer buyQuantity,
            Integer getQuantity,
            BigDecimal minOrderAmount,
            Set<Long> productIds,
            boolean coupon,
            Instant endsAt
    ) {
        public Offer {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(level, "level");
            Objects.requireNonNull(endsAt, "endsAt");
            productIds = Set.copyOf(productIds);
        }
    }
}
