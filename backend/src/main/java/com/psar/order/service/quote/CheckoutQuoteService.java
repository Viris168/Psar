package com.psar.order.service.quote;

import com.psar.catalog.dto.response.SellableProduct;
import com.psar.catalog.service.ProductCatalogService;
import com.psar.common.exception.BusinessRuleException;
import com.psar.common.exception.ErrorCode;
import com.psar.loyalty.dto.response.VoucherCheck;
import com.psar.loyalty.dto.response.VoucherOffer;
import com.psar.loyalty.service.VoucherService;
import com.psar.order.dto.response.CheckoutQuoteResponse;
import com.psar.order.entity.Cart;
import com.psar.order.entity.CartItem;
import com.psar.order.entity.DeliveryType;
import com.psar.order.entity.PaymentMethod;
import com.psar.order.repository.CartRepository;
import com.psar.order.service.delivery.DeliveryQuote;
import com.psar.order.service.delivery.DeliveryQuoteService;
import com.psar.order.service.pricing.PricingCalculator;
import com.psar.order.service.pricing.PricingInput;
import com.psar.order.service.pricing.PricingResult;
import com.psar.promotion.dto.request.PromotionCartLine;
import com.psar.promotion.dto.response.OfferSet;
import com.psar.promotion.dto.response.PromotionOffer;
import com.psar.promotion.service.PromotionService;
import com.psar.subscription.dto.response.Membership;
import com.psar.subscription.service.MembershipService;
import com.psar.user.dto.response.AddressSnapshot;
import com.psar.user.service.AddressLookupService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * What the current cart would cost, without placing an order. It runs the same steps as checkout
 * (architecture.md §5.1, steps 1–4): purchasable products with current DB prices, DeliveryQuoteService for the
 * delivery rules and fee, MembershipService for member benefits, PromotionService for the promotions that can
 * apply, PricingCalculator for the totals. Checkout can call {@link #price} with its locked
 * cart's lines so the numbers always match.
 */
@Service
@RequiredArgsConstructor
public class CheckoutQuoteService {

    private final CartRepository cartRepository;
    private final ProductCatalogService productCatalogService;
    private final AddressLookupService addressLookupService;
    private final DeliveryQuoteService deliveryQuoteService;
    private final PricingCalculator pricingCalculator;
    private final PromotionService promotionService;
    private final VoucherService voucherService;
    private final MembershipService membershipService;
    private final Clock clock;

    /**
     * The quote for my cart: 404 for someone else's address, 422 for an empty cart or a delivery rule.
     *
     * @param couponCode optional
     */
    @Transactional(readOnly = true)
    public CheckoutQuoteResponse quote(Long userId, UUID addressPublicId, PaymentMethod method, String couponCode,
                                       String voucherCode) {
        Map<Long, Integer> quantities = quantities(
                cartRepository.findByUserId(userId).map(Cart::getItems).orElse(List.of()));
        AddressSnapshot address = addressLookupService.requireOwned(userId, addressPublicId);
        return toResponse(price(userId, quantities, address, method, couponCode, voucherCode));
    }

    /**
     * Prices cart lines (product id → quantity, in cart order) for this customer, an address, a payment method and
     * an optional coupon. Empty → 422; a product that can't be bought any more → 422 naming it. Prices come from
     * the database only. A coupon or voucher that can't be used is not an error here: {@link PricedCart#offers} /
     * {@link PricedCart#voucher} and {@link PricingResult#couponStatus} / {@link PricingResult#voucherStatus} say
     * why, and the caller decides (quote: show it; checkout: 422).
     */
    @Transactional(readOnly = true)
    public PricedCart price(Long userId, Map<Long, Integer> quantities, AddressSnapshot address,
                            PaymentMethod method, String couponCode, String voucherCode) {
        if (quantities.isEmpty()) {
            throw new BusinessRuleException("Your cart is empty");
        }
        Map<Long, SellableProduct> products = productCatalogService.sellable(quantities.keySet());
        List<PricingInput.Line> lines = quantities.entrySet().stream().map(entry -> {
            SellableProduct product = products.get(entry.getKey());
            if (product == null || !product.purchasable()) {
                throw new BusinessRuleException((product == null ? "A product in your cart" : product.name())
                        + " is no longer available; remove it from your cart");
            }
            return new PricingInput.Line(product.id(), entry.getValue(), product.sellPrice());
        }).toList();

        DeliveryQuote delivery = deliveryQuoteService.quote(address, method);
        List<PromotionCartLine> promotionLines = lines.stream().map(line -> {
            SellableProduct product = products.get(line.productId());
            return new PromotionCartLine(product.id(), product.categoryId(), product.parentCategoryId());
        }).toList();
        Instant now = clock.instant();
        Membership membership = membershipService.membership(userId, now);
        OfferSet offers = promotionService.offersFor(userId, promotionLines, couponCode, membership.member(), now);
        VoucherCheck voucher = voucherService.forCheckout(userId, voucherCode, now);
        boolean memberFreeDelivery = memberFreeDelivery(membership, address);
        PricingResult pricing = pricingCalculator.price(new PricingInput(lines, delivery.fee(),
                offers.offers().stream().map(CheckoutQuoteService::toPricing).toList(),
                voucher.offer() == null ? null : toPricing(voucher.offer()), memberFreeDelivery));
        return new PricedCart(address, method, delivery, products, offers, voucher, membership, pricing);
    }

    /** Free member delivery: a member whose current plan gives free city delivery, on a CITY order. */
    private static boolean memberFreeDelivery(Membership membership, AddressSnapshot address) {
        return membership.freeCityDelivery() && DeliveryType.CITY.name().equals(address.deliveryType());
    }

    /** Loyalty module record → pricing's own (the type travels as its name). */
    private static PricingInput.Voucher toPricing(VoucherOffer voucher) {
        return new PricingInput.Voucher(voucher.redemptionId(), PricingInput.VoucherType.valueOf(voucher.type()),
                voucher.discountAmount(), voucher.productId());
    }

    /** Promotion module record → pricing's own (enum names travel as strings between modules). */
    private static PricingInput.Offer toPricing(PromotionOffer offer) {
        return new PricingInput.Offer(offer.id(), offer.name(), PricingInput.OfferType.valueOf(offer.type()),
                PricingInput.OfferLevel.valueOf(offer.level()), offer.value(), offer.maxDiscount(),
                offer.buyQuantity(), offer.getQuantity(), offer.minOrderAmount(), offer.productIds(),
                offer.isCoupon(), offer.endsAt());
    }

    /**
     * Why the entered coupon is not used in this priced cart, for the customer: the eligibility problem
     * (unknown, expired, used up, …) or what pricing found (below the minimum, no better than the automatic
     * promotion). Null if no code was entered or it applies.
     */
    public static String couponProblem(PricedCart cart) {
        OfferSet offers = cart.offers();
        String code = offers.couponCode();
        if (code == null) {
            return null;
        }
        if (offers.couponProblem() != null) {
            return offers.couponProblem();
        }
        PromotionOffer coupon = offers.coupon().orElse(null);
        PricingResult.CouponStatus status = cart.pricing().couponStatus();
        if (coupon == null || status == PricingResult.CouponStatus.NONE) {
            return "Coupon " + code + " can't be used on this order";
        }
        return switch (status) {
            case APPLIED -> null;
            case BELOW_MINIMUM -> "Coupon " + code + " needs an order of at least $"
                    + PricingCalculator.money(coupon.minOrderAmount()).toPlainString();
            case NOT_BETTER -> "Coupon " + code + " gives no more off the products in your cart than their "
                    + "current promotion";
            case NO_BENEFIT -> memberFreeDelivery(cart.membership(), cart.address())
                    ? "Coupon " + code + " gives nothing off: delivery on this order is already free for members"
                    : "Coupon " + code + " gives nothing off this order";
            case NONE -> throw new IllegalStateException("handled above");
        };
    }

    /**
     * Why the entered voucher is not used in this priced cart, for the customer: what {@code VoucherService} found
     * (not found, used, expired) or that it would take nothing off this order. Null if no code was entered or it
     * applies.
     */
    public static String voucherProblem(PricedCart cart) {
        VoucherCheck check = cart.voucher();
        if (check.code() == null) {
            return null;
        }
        if (check.problem() != null) {
            return check.problem();
        }
        VoucherOffer voucher = check.offer();
        if (voucher == null) {
            return "Voucher " + check.code() + " can't be used on this order";
        }
        return switch (cart.pricing().voucherStatus()) {
            case APPLIED -> null;
            case NONE -> "Voucher " + check.code() + " can't be used on this order";
            case NO_BENEFIT -> "Voucher " + check.code() + " " + noBenefitReason(cart, voucher);
        };
    }

    private static String noBenefitReason(PricedCart cart, VoucherOffer voucher) {
        return switch (PricingInput.VoucherType.valueOf(voucher.type())) {
            case FREE_DELIVERY -> memberFreeDelivery(cart.membership(), cart.address())
                    ? "gives nothing off: delivery on this order is already free for members"
                    : "gives nothing off: delivery on this order is already free";
            case FREE_PRODUCT -> cart.products().containsKey(voucher.productId())
                    ? "gives nothing off: that product is already free in your cart"
                    : "(" + voucher.rewardName() + ") needs its product in your cart";
            case DISCOUNT_VOUCHER -> "gives nothing off: nothing is left to discount on this order";
        };
    }

    /** Checkout: an entered voucher that doesn't apply is never silently dropped → 422 VOUCHER_INVALID. */
    public static void requireVoucherApplies(PricedCart cart) {
        String problem = voucherProblem(cart);
        if (problem != null) {
            throw new BusinessRuleException(ErrorCode.VOUCHER_INVALID, problem);
        }
    }

    /** Checkout: an entered coupon that doesn't apply is never silently dropped → 422 COUPON_INVALID. */
    public static void requireCouponApplies(PricedCart cart) {
        String problem = couponProblem(cart);
        if (problem != null) {
            throw new BusinessRuleException(ErrorCode.COUPON_INVALID, problem);
        }
    }

    private static CheckoutQuoteResponse toResponse(PricedCart cart) {
        PricingResult pricing = cart.pricing();
        Map<Long, String> names = cart.offers().offers().stream()
                .collect(Collectors.toMap(PromotionOffer::id, PromotionOffer::name, (a, b) -> a));
        List<CheckoutQuoteResponse.Line> lines = pricing.lines().stream().map(line -> {
            SellableProduct product = cart.products().get(line.productId());
            return new CheckoutQuoteResponse.Line(product.publicId(), product.slug(), product.name(),
                    product.nameKh(), product.unit(), product.mainImageUrl(), line.quantity(), line.freeQuantity(), line.unitPrice(),
                    line.discountAmount(), line.lineTotal(),
                    line.appliedOfferId() == null ? null : names.get(line.appliedOfferId()));
        }).toList();
        List<CheckoutQuoteResponse.AppliedPromotion> promotions = pricing.appliedOffers().stream()
                .map(applied -> new CheckoutQuoteResponse.AppliedPromotion(names.get(applied.offerId()),
                        applied.level().name(), applied.discountAmount()))
                .toList();
        String code = cart.offers().couponCode();
        String problem = couponProblem(cart);
        CheckoutQuoteResponse.Coupon coupon = code == null ? null
                : new CheckoutQuoteResponse.Coupon(code, problem == null, problem);
        VoucherCheck check = cart.voucher();
        String voucherProblem = voucherProblem(cart);
        CheckoutQuoteResponse.Voucher voucher = check.code() == null ? null
                : new CheckoutQuoteResponse.Voucher(check.code(),
                check.offer() == null ? null : check.offer().rewardName(), voucherProblem == null, voucherProblem);
        Membership membership = cart.membership();
        CheckoutQuoteResponse.Member member = new CheckoutQuoteResponse.Member(membership.member(),
                membership.planName(), membership.memberUntil(), memberFreeDelivery(membership, cart.address()),
                pricing.memberDeliverySaving());
        return new CheckoutQuoteResponse(lines, pricing.subtotal(), pricing.productDiscount(),
                pricing.orderDiscount(), pricing.rewardDiscount(), pricing.deliveryFee(), pricing.total(),
                DeliveryType.valueOf(cart.address().deliveryType()),
                cart.delivery().company() == null ? null : cart.delivery().company().name(),
                cart.paymentMethod(), promotions, coupon, voucher, member);
    }

    /** Cart item quantities in cart order (for callers that already hold the cart, e.g. checkout). */
    public static Map<Long, Integer> quantities(List<CartItem> items) {
        Map<Long, Integer> quantities = new LinkedHashMap<>();
        items.forEach(item -> quantities.merge(item.getProductId(), item.getQuantity(), Integer::sum));
        return quantities;
    }
}
