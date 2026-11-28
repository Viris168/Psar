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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The reward voucher slot in {@link PricingCalculator#price} (task/task7.md "Voucher rules"): pure unit tests. */
class PricingCalculatorVoucherTest {

    private static final Instant IN_30_DAYS = Instant.parse("2026-11-28T00:00:00Z").plus(Duration.ofDays(30));

    private final PricingCalculator calculator = new PricingCalculator();

    // ---------------------------------------------------------------- each type

    @Test
    void price_noVoucher_statusNone() {
        PricingResult result = price("1.50", List.of(line(1L, 1, "10.00")), null);

        assertThat(result.voucherStatus()).isEqualTo(VoucherStatus.NONE);
        assertThat(result.rewardDiscount()).isEqualTo(amount("0.00"));
        assertThat(result.total()).isEqualTo(amount("11.50"));
    }

    @Test
    void price_discountVoucher_amountOffProductsNotFee() {
        PricingResult result = price("1.50", List.of(line(1L, 2, "10.00")), discount("5.00"));

        assertThat(result.voucherStatus()).isEqualTo(VoucherStatus.APPLIED);
        assertThat(result.rewardDiscount()).isEqualTo(amount("5.00"));
        assertThat(result.deliveryFee()).isEqualTo(amount("1.50"));
        assertThat(result.total()).isEqualTo(amount("16.50"));
    }

    @Test
    void price_discountVoucherLargerThanProducts_cappedFeeStillPaid() {
        PricingResult result = price("1.50", List.of(line(1L, 1, "10.00")), discount("15.00"));

        assertThat(result.voucherStatus()).isEqualTo(VoucherStatus.APPLIED);
        assertThat(result.rewardDiscount()).isEqualTo(amount("10.00"));
        assertThat(result.total()).isEqualTo(amount("1.50"));
    }

    @Test
    void price_freeProduct_oneUnitOffItsLine() {
        PricingResult result = price("1.00", List.of(line(1L, 1, "10.00"), line(2L, 3, "4.50")), freeProduct(2L));

        assertThat(result.voucherStatus()).isEqualTo(VoucherStatus.APPLIED);
        assertThat(result.rewardDiscount()).isEqualTo(amount("4.50"));
        assertThat(result.lines().get(1).discountAmount()).as("item discounts unchanged").isEqualTo(amount("0.00"));
        assertThat(result.total()).isEqualTo(amount("20.00"));
    }

    @Test
    void price_freeProductNotInCart_noBenefit() {
        PricingResult result = price("1.00", List.of(line(1L, 1, "10.00")), freeProduct(3L));

        assertThat(result.voucherStatus()).isEqualTo(VoucherStatus.NO_BENEFIT);
        assertThat(result.rewardDiscount()).isEqualTo(amount("0.00"));
        assertThat(result.total()).isEqualTo(amount("11.00"));
    }

    @Test
    void price_freeDelivery_feeZero() {
        PricingResult result = price("2.50", List.of(line(1L, 1, "10.00")), freeDelivery());

        assertThat(result.voucherStatus()).isEqualTo(VoucherStatus.APPLIED);
        assertThat(result.rewardDiscount()).isEqualTo(amount("0.00"));
        assertThat(result.deliveryFee()).isEqualTo(amount("0.00"));
        assertThat(result.total()).isEqualTo(amount("10.00"));
    }

    @Test
    void price_freeDeliveryWithFreeDeliveryPromotion_noBenefit() {
        PricingResult result = price("2.50", List.of(line(1L, 1, "10.00")), freeDelivery(), freeDeliveryOffer(30L));

        assertThat(result.voucherStatus()).isEqualTo(VoucherStatus.NO_BENEFIT);
        assertThat(result.appliedOffers()).extracting(PricingResult.AppliedOffer::offerId).containsExactly(30L);
        assertThat(result.deliveryFee()).isEqualTo(amount("0.00"));
        assertThat(result.total()).isEqualTo(amount("10.00"));
    }

    @Test
    void price_freeDeliveryFeeAlreadyZero_noBenefit() {
        PricingResult result = price("0", List.of(line(1L, 1, "10.00")), freeDelivery());

        assertThat(result.voucherStatus()).isEqualTo(VoucherStatus.NO_BENEFIT);
    }

    // ---------------------------------------------------------------- caps and combinations

    @Test
    void price_freeProductAfterItemPromotion_onlyWhatIsLeftOfTheLine() {
        PricingResult result = price("1.00", List.of(line(1L, 1, "10.00"), line(2L, 1, "4.50")), freeProduct(2L),
                itemPercentage(10L, "50", 2L));

        assertThat(result.productDiscount()).isEqualTo(amount("2.25"));
        assertThat(result.rewardDiscount()).isEqualTo(amount("2.25"));
        assertThat(result.total()).isEqualTo(amount("11.00"));
    }

    @Test
    void price_freeProductLineAlreadyFree_noBenefit() {
        PricingResult result = price("1.00", List.of(line(1L, 1, "10.00"), line(2L, 1, "4.50")), freeProduct(2L),
                itemPercentage(10L, "100", 2L));

        assertThat(result.voucherStatus()).isEqualTo(VoucherStatus.NO_BENEFIT);
        assertThat(result.rewardDiscount()).isEqualTo(amount("0.00"));
        assertThat(result.total()).isEqualTo(amount("11.00"));
    }

    @Test
    void price_discountVoucherAfterCouponTookEverything_noBenefit() {
        PricingResult result = price("1.00", List.of(line(1L, 1, "10.00")), discount("5.00"),
                coupon(orderFixed(20L, "10.00")));

        assertThat(result.couponStatus()).isEqualTo(CouponStatus.APPLIED);
        assertThat(result.voucherStatus()).isEqualTo(VoucherStatus.NO_BENEFIT);
        assertThat(result.total()).isEqualTo(amount("1.00"));
    }

    @Test
    void price_freeProductAfterOrderCoupon_cappedByProductsLeft() {
        PricingResult result = price("1.50", List.of(line(1L, 1, "10.00")), freeProduct(1L),
                coupon(orderFixed(20L, "8.00")));

        assertThat(result.voucherStatus()).isEqualTo(VoucherStatus.APPLIED);
        assertThat(result.rewardDiscount()).isEqualTo(amount("2.00"));
        assertThat(result.total()).as("the fee is never discounted").isEqualTo(amount("1.50"));
    }

    @Test
    void price_freeDeliveryWithOrderPercentage_bothApply() {
        PricingResult result = price("2.00", List.of(line(1L, 2, "10.00")), freeDelivery(),
                orderPercentage(20L, "10"));

        assertThat(result.orderDiscount()).isEqualTo(amount("2.00"));
        assertThat(result.voucherStatus()).isEqualTo(VoucherStatus.APPLIED);
        assertThat(result.deliveryFee()).isEqualTo(amount("0.00"));
        assertThat(result.total()).isEqualTo(amount("18.00"));
    }

    @Test
    void price_discountVoucherWithCouponAndItemPromotion_allThreeSlots() {
        PricingResult result = price("2.00", List.of(line(1L, 2, "10.00"), line(2L, 1, "4.50")), discount("5.00"),
                itemPercentage(10L, "10", 1L), coupon(orderFixed(20L, "3.00")));

        assertThat(result.productDiscount()).isEqualTo(amount("2.00"));
        assertThat(result.orderDiscount()).isEqualTo(amount("3.00"));
        assertThat(result.rewardDiscount()).isEqualTo(amount("5.00"));
        assertThat(result.total()).isEqualTo(amount("16.50"));
    }

    @Test
    void price_invalidVoucher_throws() {
        List<PricingInput.Line> lines = List.of(line(1L, 1, "10.00"));
        assertThatThrownBy(() -> price("0", lines, new Voucher(1L, VoucherType.DISCOUNT_VOUCHER, null, null)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> price("0", lines, new Voucher(1L, VoucherType.FREE_PRODUCT, null, null)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // ---------------------------------------------------------------- hand-calculated carts

    static Stream<Arguments> carts() {
        return Stream.of(
                // 20.00 - 5.00 + 1.50
                cart("discount", "1.50", List.of(line(1L, 2, "10.00")), discount("5.00"), List.of(),
                        "20.00", "0.00", "0.00", "5.00", "1.50", "16.50", VoucherStatus.APPLIED),
                // 10.00 capped at 10.00, fee kept
                cart("discount > products", "1.50", List.of(line(1L, 1, "10.00")), discount("15.00"), List.of(),
                        "10.00", "0.00", "0.00", "10.00", "1.50", "1.50", VoucherStatus.APPLIED),
                // 24.50 - 2.00 (10% of 20.00) - 3.00 coupon - 5.00 + 2.00
                cart("item + coupon + discount", "2.00", List.of(line(1L, 2, "10.00"), line(2L, 1, "4.50")),
                        discount("5.00"), List.of(itemPercentage(10L, "10", 1L), coupon(orderFixed(20L, "3.00"))),
                        "24.50", "2.00", "3.00", "5.00", "2.00", "16.50", VoucherStatus.APPLIED),
                // 30.00 + 1.98 = 31.98; 10% = 3.198 -> 3.20; - 2.00; + 1.25
                cart("order % coupon + discount", "1.25", List.of(line(1L, 3, "10.00"), line(3L, 2, "0.99")),
                        discount("2.00"), List.of(coupon(orderPercentage(20L, "10"))),
                        "31.98", "0.00", "3.20", "2.00", "1.25", "28.03", VoucherStatus.APPLIED),
                // 10.00 + 13.50 = 23.50; one 4.50 free; + 1.00
                cart("free product", "1.00", List.of(line(1L, 1, "10.00"), line(2L, 3, "4.50")), freeProduct(2L),
                        List.of(), "23.50", "0.00", "0.00", "4.50", "1.00", "20.00", VoucherStatus.APPLIED),
                // buy 1 get 1 on 2 x 4.50: 4.50 off, 4.50 left -> the voucher takes the other unit
                cart("free product after bxgy", "1.00", List.of(line(2L, 2, "4.50")), freeProduct(2L),
                        List.of(buyXGetY(10L, 1, 1, 2L)),
                        "9.00", "4.50", "0.00", "4.50", "1.00", "1.00", VoucherStatus.APPLIED),
                // 14.50 - 2.25 (50% of 4.50) - 2.25 (what is left of the line) + 1.00
                cart("free product after 50%", "1.00", List.of(line(1L, 1, "10.00"), line(2L, 1, "4.50")),
                        freeProduct(2L), List.of(itemPercentage(10L, "50", 2L)),
                        "14.50", "2.25", "0.00", "2.25", "1.00", "11.00", VoucherStatus.APPLIED),
                // coupon 8.00 leaves 2.00 of the products: the free 10.00 unit is capped at 2.00
                cart("free product after coupon", "1.50", List.of(line(1L, 1, "10.00")), freeProduct(1L),
                        List.of(coupon(orderFixed(20L, "8.00"))),
                        "10.00", "0.00", "8.00", "2.00", "1.50", "1.50", VoucherStatus.APPLIED),
                cart("free product missing", "1.00", List.of(line(1L, 1, "10.00")), freeProduct(3L), List.of(),
                        "10.00", "0.00", "0.00", "0.00", "1.00", "11.00", VoucherStatus.NO_BENEFIT),
                // 20.00 - 2.00 (10%) + 0 fee
                cart("free delivery + order %", "2.00", List.of(line(1L, 2, "10.00")), freeDelivery(),
                        List.of(orderPercentage(20L, "10")),
                        "20.00", "0.00", "2.00", "0.00", "0.00", "18.00", VoucherStatus.APPLIED),
                cart("free delivery twice", "2.50", List.of(line(1L, 1, "10.00")), freeDelivery(),
                        List.of(freeDeliveryOffer(30L)),
                        "10.00", "0.00", "0.00", "0.00", "0.00", "10.00", VoucherStatus.NO_BENEFIT),
                // 9.99 - 9.99 coupon: nothing left for the voucher
                cart("coupon took all", "0.75", List.of(line(3L, 1, "0.99"), line(1L, 1, "9.00")),
                        discount("1.00"), List.of(coupon(orderFixed(20L, "50.00"))),
                        "9.99", "0.00", "9.99", "0.00", "0.75", "0.75", VoucherStatus.NO_BENEFIT));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("carts")
    void price_handCalculatedCart_expectedTotals(String name, String fee, List<PricingInput.Line> lines,
                                                 Voucher voucher, List<Offer> offers, String subtotal,
                                                 String productDiscount, String orderDiscount, String rewardDiscount,
                                                 String deliveryFee, String total, VoucherStatus status) {
        PricingResult result = calculator.price(new PricingInput(lines, new BigDecimal(fee), offers, voucher));

        assertThat(result.subtotal()).as("subtotal").isEqualTo(amount(subtotal));
        assertThat(result.productDiscount()).as("productDiscount").isEqualTo(amount(productDiscount));
        assertThat(result.orderDiscount()).as("orderDiscount").isEqualTo(amount(orderDiscount));
        assertThat(result.rewardDiscount()).as("rewardDiscount").isEqualTo(amount(rewardDiscount));
        assertThat(result.deliveryFee()).as("deliveryFee").isEqualTo(amount(deliveryFee));
        assertThat(result.total()).as("total").isEqualTo(amount(total));
        assertThat(result.total().signum()).as("never below 0").isGreaterThanOrEqualTo(0);
        assertThat(result.voucherStatus()).as("voucherStatus").isEqualTo(status);
        assertThat(result.subtotal().subtract(result.productDiscount()).subtract(result.orderDiscount())
                .subtract(result.rewardDiscount()).add(result.deliveryFee()))
                .as("subtotal - discounts + fee = total").isEqualTo(result.total());
    }

    // ---------------------------------------------------------------- helpers

    @SuppressWarnings("java:S107")
    private static Arguments cart(String name, String fee, List<PricingInput.Line> lines, Voucher voucher,
                                  List<Offer> offers, String subtotal, String productDiscount, String orderDiscount,
                                  String rewardDiscount, String deliveryFee, String total, VoucherStatus status) {
        return Arguments.of(name, fee, lines, voucher, offers, subtotal, productDiscount, orderDiscount,
                rewardDiscount, deliveryFee, total, status);
    }

    private PricingResult price(String fee, List<PricingInput.Line> lines, Voucher voucher, Offer... offers) {
        return calculator.price(new PricingInput(lines, new BigDecimal(fee), List.of(offers), voucher));
    }

    private static PricingInput.Line line(Long productId, int quantity, String unitPrice) {
        return new PricingInput.Line(productId, quantity, new BigDecimal(unitPrice));
    }

    private static BigDecimal amount(String value) {
        return new BigDecimal(value);
    }

    private static Voucher discount(String amount) {
        return new Voucher(100L, VoucherType.DISCOUNT_VOUCHER, new BigDecimal(amount), null);
    }

    private static Voucher freeProduct(Long productId) {
        return new Voucher(101L, VoucherType.FREE_PRODUCT, null, productId);
    }

    private static Voucher freeDelivery() {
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
