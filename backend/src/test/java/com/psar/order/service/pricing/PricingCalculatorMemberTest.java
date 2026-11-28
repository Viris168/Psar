package com.psar.order.service.pricing;

import com.psar.order.service.pricing.PricingInput.Offer;
import com.psar.order.service.pricing.PricingInput.OfferLevel;
import com.psar.order.service.pricing.PricingInput.OfferType;
import com.psar.order.service.pricing.PricingInput.Voucher;
import com.psar.order.service.pricing.PricingInput.VoucherType;
import com.psar.order.service.pricing.PricingResult.CouponStatus;
import com.psar.order.service.pricing.PricingResult.VoucherStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** Free member delivery in {@link PricingCalculator#price} (task/task8.md "Benefit rules"): pure unit tests. */
class PricingCalculatorMemberTest {

    private static final Instant IN_30_DAYS = Instant.parse("2026-11-28T00:00:00Z").plus(Duration.ofDays(30));

    private final PricingCalculator calculator = new PricingCalculator();

    @Test
    void price_memberCity_feeZeroAndSaving() {
        PricingResult result = price(true, "1.50", List.of(line(1L, 2, "10.00")), null);

        assertThat(result.deliveryFee()).isEqualTo(amount("0.00"));
        assertThat(result.memberDeliverySaving()).isEqualTo(amount("1.50"));
        assertThat(result.total()).isEqualTo(amount("20.00"));
        assertThat(result.appliedOffers()).isEmpty();
    }

    @Test
    void price_notMember_noSaving() {
        PricingResult result = price(false, "1.50", List.of(line(1L, 2, "10.00")), null);

        assertThat(result.deliveryFee()).isEqualTo(amount("1.50"));
        assertThat(result.memberDeliverySaving()).isEqualTo(amount("0.00"));
        assertThat(result.total()).isEqualTo(amount("21.50"));
    }

    @Test
    void price_memberProvince_paysCompanyFee() {
        // a PROVINCE order never has memberFreeDelivery (CheckoutQuoteService: only CITY), so the company fee stays
        PricingResult result = price(false, "2.50", List.of(line(1L, 1, "10.00")), null);

        assertThat(result.deliveryFee()).isEqualTo(amount("2.50"));
        assertThat(result.memberDeliverySaving()).isEqualTo(amount("0.00"));
        assertThat(result.total()).isEqualTo(amount("12.50"));
    }

    @Test
    void price_memberWithFreeDeliveryPromotion_otherOrderOfferWins() {
        PricingResult result = price(true, "1.50", List.of(line(1L, 2, "10.00")), null,
                freeDeliveryOffer(30L), orderPercentage(31L, "10"));

        assertThat(result.appliedOffers()).extracting(PricingResult.AppliedOffer::offerId).containsExactly(31L);
        assertThat(result.orderDiscount()).isEqualTo(amount("2.00"));
        assertThat(result.deliveryFee()).isEqualTo(amount("0.00"));
        assertThat(result.memberDeliverySaving()).isEqualTo(amount("1.50"));
        assertThat(result.total()).isEqualTo(amount("18.00"));
    }

    @Test
    void price_memberWithOnlyFreeDeliveryPromotion_notApplied() {
        PricingResult result = price(true, "1.50", List.of(line(1L, 2, "10.00")), null, freeDeliveryOffer(30L));

        assertThat(result.appliedOffers()).as("gives nothing, so not counted").isEmpty();
        assertThat(result.total()).isEqualTo(amount("20.00"));
    }

    @Test
    void price_notMemberWithFreeDeliveryPromotion_stillWaivesFee() {
        PricingResult result = price(false, "1.50", List.of(line(1L, 2, "10.00")), null,
                freeDeliveryOffer(30L), orderFixed(31L, "1.00"));

        assertThat(result.appliedOffers()).extracting(PricingResult.AppliedOffer::offerId).containsExactly(30L);
        assertThat(result.deliveryFee()).isEqualTo(amount("0.00"));
        assertThat(result.memberDeliverySaving()).isEqualTo(amount("0.00"));
        assertThat(result.total()).isEqualTo(amount("20.00"));
    }

    @Test
    void price_memberWithFreeDeliveryCoupon_noBenefitAndAutomaticOfferTakesSlot() {
        PricingResult result = price(true, "1.50", List.of(line(1L, 2, "10.00")), null,
                coupon(freeDeliveryOffer(30L)), orderFixed(31L, "3.00"));

        assertThat(result.couponStatus()).isEqualTo(CouponStatus.NO_BENEFIT);
        assertThat(result.appliedOffers()).extracting(PricingResult.AppliedOffer::offerId).containsExactly(31L);
        assertThat(result.orderDiscount()).isEqualTo(amount("3.00"));
        assertThat(result.total()).isEqualTo(amount("17.00"));
    }

    @Test
    void price_memberWithFreeDeliveryCouponBelowMinimum_noBenefit() {
        Offer belowMinimum = new Offer(30L, "fd", OfferType.FREE_DELIVERY, OfferLevel.ORDER, null, null, null, null,
                new BigDecimal("100.00"), Set.of(), true, IN_30_DAYS);

        PricingResult result = price(true, "1.50", List.of(line(1L, 2, "10.00")), null, belowMinimum);

        assertThat(result.couponStatus()).as("membership is the reason, checked first")
                .isEqualTo(CouponStatus.NO_BENEFIT);
        assertThat(result.appliedOffers()).isEmpty();
    }

    @Test
    void price_notMemberWithFreeDeliveryCoupon_applied() {
        PricingResult result = price(false, "1.50", List.of(line(1L, 2, "10.00")), null,
                coupon(freeDeliveryOffer(30L)));

        assertThat(result.couponStatus()).isEqualTo(CouponStatus.APPLIED);
        assertThat(result.deliveryFee()).isEqualTo(amount("0.00"));
        assertThat(result.total()).isEqualTo(amount("20.00"));
    }

    @Test
    void price_memberWithPercentageCoupon_applied() {
        PricingResult result = price(true, "1.50", List.of(line(1L, 2, "10.00")), null,
                coupon(orderPercentage(30L, "10")));

        assertThat(result.couponStatus()).isEqualTo(CouponStatus.APPLIED);
        assertThat(result.total()).isEqualTo(amount("18.00"));
    }

    @Test
    void price_memberWithFreeDeliveryVoucher_noBenefit() {
        PricingResult result = price(true, "1.50", List.of(line(1L, 2, "10.00")), freeDeliveryVoucher());

        assertThat(result.voucherStatus()).isEqualTo(VoucherStatus.NO_BENEFIT);
        assertThat(result.deliveryFee()).isEqualTo(amount("0.00"));
        assertThat(result.memberDeliverySaving()).isEqualTo(amount("1.50"));
        assertThat(result.total()).isEqualTo(amount("20.00"));
    }

    @Test
    void price_memberFeeAlreadyZero_noSaving() {
        PricingResult result = price(true, "0", List.of(line(1L, 1, "10.00")), null);

        assertThat(result.memberDeliverySaving()).isEqualTo(amount("0.00"));
        assertThat(result.total()).isEqualTo(amount("10.00"));
    }

    // ---------------------------------------------------------------- hand-calculated carts

    static Stream<Arguments> memberCarts() {
        return Stream.of(
                // 3 × 20.00 = 60.00; member: fee 1.50 waived
                cart("member $60 CITY", true, "1.50", List.of(line(1L, 3, "20.00")), null, List.of(),
                        "60.00", "0.00", "0.00", "0.00", "0.00", "1.50", "60.00"),
                // 10.00 (50% → 5.00) + 2 × 4.50 = 19.00; after items 14.00; coupon 10% → 1.40; 12.60; voucher 5.00
                // → 7.60; fee waived
                cart("item promo + coupon + voucher", true, "1.50",
                        List.of(line(1L, 1, "10.00"), line(2L, 2, "4.50")), discountVoucher("5.00"),
                        List.of(itemPercentage(10L, "50", 1L), coupon(orderPercentage(30L, "10"))),
                        "19.00", "5.00", "1.40", "5.00", "0.00", "1.50", "7.60"),
                // 2 × 3.00 = 6.00; voucher 15.00 capped at 6.00 → total 0 (fee waived, nothing left)
                cart("voucher larger than products", true, "1.50", List.of(line(1L, 2, "3.00")),
                        discountVoucher("15.00"), List.of(),
                        "6.00", "0.00", "0.00", "6.00", "0.00", "1.50", "0.00"),
                // 25.00; FREE_DELIVERY promotion gives nothing; fixed 4.00 takes the slot → 21.00
                cart("free delivery promo loses to fixed", true, "2.00", List.of(line(1L, 1, "25.00")), null,
                        List.of(freeDeliveryOffer(30L), orderFixed(31L, "4.00")),
                        "25.00", "0.00", "4.00", "0.00", "0.00", "2.00", "21.00"),
                // buy 2 get 1 on 3 × 5.00 → 5.00 off; 10.00; free product voucher on product 2 (8.00) → 2.00
                cart("bxgy + free product voucher", true, "1.25",
                        List.of(line(1L, 3, "5.00"), line(2L, 1, "8.00")), freeProductVoucher(2L),
                        List.of(buyXGetY(10L, 2, 1, 1L)),
                        "23.00", "5.00", "0.00", "8.00", "0.00", "1.25", "10.00"),
                // not a member (or PROVINCE): 2 × 12.50 = 25.00; 10% → 2.50; fee 3.00 → 25.50
                cart("not member pays fee", false, "3.00", List.of(line(1L, 2, "12.50")), null,
                        List.of(orderPercentage(31L, "10")),
                        "25.00", "0.00", "2.50", "0.00", "3.00", "0.00", "25.50")
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("memberCarts")
    @SuppressWarnings("java:S107")
    void price_handCalculatedMemberCart_expectedTotals(String name, boolean member, String fee,
                                                       List<PricingInput.Line> lines, Voucher voucher,
                                                       List<Offer> offers, String subtotal, String productDiscount,
                                                       String orderDiscount, String rewardDiscount,
                                                       String deliveryFee, String saving, String total) {
        PricingResult result = calculator.price(new PricingInput(lines, new BigDecimal(fee), offers, voucher, member));

        assertThat(result.subtotal()).as("subtotal").isEqualTo(amount(subtotal));
        assertThat(result.productDiscount()).as("productDiscount").isEqualTo(amount(productDiscount));
        assertThat(result.orderDiscount()).as("orderDiscount").isEqualTo(amount(orderDiscount));
        assertThat(result.rewardDiscount()).as("rewardDiscount").isEqualTo(amount(rewardDiscount));
        assertThat(result.deliveryFee()).as("deliveryFee").isEqualTo(amount(deliveryFee));
        assertThat(result.memberDeliverySaving()).as("memberDeliverySaving").isEqualTo(amount(saving));
        assertThat(result.total()).as("total").isEqualTo(amount(total));
        assertThat(result.total().signum()).as("never below 0").isGreaterThanOrEqualTo(0);
        assertThat(result.subtotal().subtract(result.productDiscount()).subtract(result.orderDiscount())
                .subtract(result.rewardDiscount()).add(result.deliveryFee()).max(BigDecimal.ZERO))
                .as("subtotal - discounts + fee = total").isEqualByComparingTo(result.total());
    }

    // ---------------------------------------------------------------- helpers

    @SuppressWarnings("java:S107")
    private static Arguments cart(String name, boolean member, String fee, List<PricingInput.Line> lines,
                                  Voucher voucher, List<Offer> offers, String subtotal, String productDiscount,
                                  String orderDiscount, String rewardDiscount, String deliveryFee, String saving,
                                  String total) {
        return Arguments.of(name, member, fee, lines, voucher, offers, subtotal, productDiscount, orderDiscount,
                rewardDiscount, deliveryFee, saving, total);
    }

    private PricingResult price(boolean member, String fee, List<PricingInput.Line> lines, Voucher voucher,
                                Offer... offers) {
        return calculator.price(new PricingInput(lines, new BigDecimal(fee), List.of(offers), voucher, member));
    }

    private static PricingInput.Line line(Long productId, int quantity, String unitPrice) {
        return new PricingInput.Line(productId, quantity, new BigDecimal(unitPrice));
    }

    private static BigDecimal amount(String value) {
        return new BigDecimal(value);
    }

    private static Voucher discountVoucher(String amount) {
        return new Voucher(100L, VoucherType.DISCOUNT_VOUCHER, new BigDecimal(amount), null);
    }

    private static Voucher freeProductVoucher(Long productId) {
        return new Voucher(101L, VoucherType.FREE_PRODUCT, null, productId);
    }

    private static Voucher freeDeliveryVoucher() {
        return new Voucher(102L, VoucherType.FREE_DELIVERY, null, null);
    }

    private static Offer itemPercentage(Long id, String percent, Long... products) {
        return new Offer(id, "item " + id, OfferType.PERCENTAGE, OfferLevel.ITEM, new BigDecimal(percent), null,
                null, null, null, Set.of(products), false, IN_30_DAYS);
    }

    private static Offer buyXGetY(Long id, int buy, int get, Long... products) {
        return new Offer(id, "bxgy " + id, OfferType.BUY_X_GET_Y, OfferLevel.ITEM, null, null, buy, get, null,
                Set.of(products), false, IN_30_DAYS);
    }

    private static Offer orderPercentage(Long id, String percent) {
        return new Offer(id, "order " + id, OfferType.PERCENTAGE, OfferLevel.ORDER, new BigDecimal(percent), null,
                null, null, null, Set.of(), false, IN_30_DAYS);
    }

    private static Offer orderFixed(Long id, String amount) {
        return new Offer(id, "order " + id, OfferType.FIXED_AMOUNT, OfferLevel.ORDER, new BigDecimal(amount), null,
                null, null, null, Set.of(), false, IN_30_DAYS);
    }

    private static Offer freeDeliveryOffer(Long id) {
        return new Offer(id, "free delivery " + id, OfferType.FREE_DELIVERY, OfferLevel.ORDER, null, null, null,
                null, null, Set.of(), false, IN_30_DAYS);
    }

    private static Offer coupon(Offer o) {
        return new Offer(o.id(), o.name(), o.type(), o.level(), o.value(), o.maxDiscount(), o.buyQuantity(),
                o.getQuantity(), o.minOrderAmount(), o.productIds(), true, o.endsAt());
    }
}
