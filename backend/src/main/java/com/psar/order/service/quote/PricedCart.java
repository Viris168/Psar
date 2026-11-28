package com.psar.order.service.quote;

import com.psar.catalog.dto.response.SellableProduct;
import com.psar.order.entity.PaymentMethod;
import com.psar.order.service.delivery.DeliveryQuote;
import com.psar.order.service.pricing.PricingResult;
import com.psar.loyalty.dto.response.VoucherCheck;
import com.psar.promotion.dto.response.OfferSet;
import com.psar.subscription.dto.response.Membership;
import com.psar.user.dto.response.AddressSnapshot;

import java.util.Map;

/**
 * A cart priced for an address and payment method: everything checkout needs to build the order
 * (address snapshot, delivery company, current products, totals). {@code products} is keyed by product id.
 * {@code offers} are the promotions that could apply (names for the response, the coupon problem if any);
 * {@code pricing.appliedOffers()} are the ones that were used. {@code voucher}: the entered voucher (or why it
 * can't be used); {@code pricing.voucherStatus()} says whether it took anything off. {@code membership}: whether
 * the customer is a member now (checkout snapshots it as {@code orders.is_member_order}).
 */
public record PricedCart(
        AddressSnapshot address,
        PaymentMethod paymentMethod,
        DeliveryQuote delivery,
        Map<Long, SellableProduct> products,
        OfferSet offers,
        VoucherCheck voucher,
        Membership membership,
        PricingResult pricing
) {
    public PricedCart {
        products = Map.copyOf(products);
    }
}
