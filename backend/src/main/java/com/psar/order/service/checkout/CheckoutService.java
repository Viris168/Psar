package com.psar.order.service.checkout;

import com.psar.catalog.dto.response.SellableProduct;
import com.psar.common.exception.BusinessRuleException;
import com.psar.common.exception.ConflictException;
import com.psar.common.exception.ErrorCode;
import com.psar.inventory.service.StockService;
import com.psar.order.dto.request.CheckoutRequest;
import com.psar.order.dto.response.CheckoutResponse;
import com.psar.order.entity.Cart;
import com.psar.order.entity.CartItem;
import com.psar.order.entity.DeliveryType;
import com.psar.order.entity.Order;
import com.psar.order.entity.OrderItem;
import com.psar.order.entity.OrderStatus;
import com.psar.order.entity.OrderStatusHistory;
import com.psar.order.entity.PaymentMethod;
import com.psar.order.event.OrderPlacedEvent;
import com.psar.order.repository.CartRepository;
import com.psar.order.repository.OrderRepository;
import com.psar.order.repository.OrderStatusHistoryRepository;
import com.psar.order.service.delivery.DeliveryQuote;
import com.psar.order.service.pricing.PricingResult;
import com.psar.order.service.quote.CheckoutQuoteService;
import com.psar.order.service.quote.PricedCart;
import com.psar.payment.dto.response.CustomerPaymentResponse;
import com.psar.payment.dto.response.PaymentView;
import com.psar.loyalty.service.VoucherUsageService;
import com.psar.payment.service.PaymentService;
import com.psar.promotion.dto.request.UsedPromotion;
import com.psar.promotion.service.PromotionUsageService;
import com.psar.user.dto.response.AddressSnapshot;
import com.psar.user.service.AddressLookupService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Turns the customer's cart into an order in <b>one transaction</b> (architecture.md §5.1). Any failure (empty
 * cart, unavailable product, delivery rule, not enough stock) rolls everything back: no order, no stock movement,
 * and the cart is kept. Prices always come from the database; the client sends none.
 */
@Service
public class CheckoutService {

    private final CartRepository cartRepository;
    private final OrderRepository orderRepository;
    private final OrderStatusHistoryRepository historyRepository;
    private final PaymentService paymentService;
    private final AddressLookupService addressLookupService;
    private final CheckoutQuoteService checkoutQuoteService;
    private final StockService stockService;
    private final PromotionUsageService promotionUsageService;
    private final VoucherUsageService voucherUsageService;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final Duration paymentTimeout;

    @SuppressWarnings("java:S107") // one collaborator per checkout step
    public CheckoutService(CartRepository cartRepository, OrderRepository orderRepository,
                           OrderStatusHistoryRepository historyRepository, PaymentService paymentService,
                           AddressLookupService addressLookupService, CheckoutQuoteService checkoutQuoteService,
                           StockService stockService, PromotionUsageService promotionUsageService,
                           VoucherUsageService voucherUsageService, ApplicationEventPublisher events, Clock clock,
                           @Value("${app.order.payment-timeout:PT15M}") Duration paymentTimeout) {
        this.cartRepository = cartRepository;
        this.orderRepository = orderRepository;
        this.historyRepository = historyRepository;
        this.paymentService = paymentService;
        this.addressLookupService = addressLookupService;
        this.checkoutQuoteService = checkoutQuoteService;
        this.stockService = stockService;
        this.promotionUsageService = promotionUsageService;
        this.voucherUsageService = voucherUsageService;
        this.events = events;
        this.clock = clock;
        this.paymentTimeout = paymentTimeout;
    }

    @Transactional
    public CheckoutResponse checkout(Long userId, CheckoutRequest request) {
        // 1. the cart, locked: a double click waits here and then finds the cart empty
        Cart cart = cartRepository.lockByUserId(userId)
                .filter(c -> !c.getItems().isEmpty())
                .orElseThrow(() -> new BusinessRuleException("Your cart is empty"));
        List<CartItem> cartItems = cart.getItems().stream()
                .sorted(Comparator.comparing(CartItem::getProductId))
                .toList();
        AddressSnapshot address = addressLookupService.requireOwned(userId, request.addressPublicId());

        // 2–4. current prices from the database, delivery rules and fee (422), promotions, pricing: the same code
        // the quote uses, so what the customer was quoted is what they pay
        PricedCart priced = checkoutQuoteService.price(userId,
                CheckoutQuoteService.quantities(cartItems), address, request.paymentMethod(), request.couponCode(),
                request.voucherCode());
        CheckoutQuoteService.requireCouponApplies(priced); // 422 COUPON_INVALID: never silently dropped
        CheckoutQuoteService.requireVoucherApplies(priced); // 422 VOUCHER_INVALID: never wasted on $0
        Map<Long, SellableProduct> products = priced.products();
        DeliveryQuote quote = priced.delivery();
        PricingResult price = priced.pricing();

        // 5. the order with its snapshots, items and first history row
        Instant now = clock.instant();
        boolean khqr = request.paymentMethod() == PaymentMethod.KHQR;
        Order order = newOrder(userId, request, address, quote, price, now, khqr);
        order.setMemberOrder(priced.membership().member()); // member points at DELIVERED, whatever happens after
        for (PricingResult.Line line : price.lines()) {
            order.addItem(newItem(line, products.get(line.productId())));
        }
        order = orderRepository.saveAndFlush(order);
        historyRepository.save(OrderStatusHistory.of(order.getId(), order.getStatus(), userId, null, now));

        // 6. reserve stock (409 INSUFFICIENT_STOCK rolls the whole checkout back), then take the promotions' uses
        // (409 PROMOTION_EXHAUSTED rolls it back too) and snapshot them in order_promotions
        reserve(order, products, userId);
        promotionUsageService.claim(order.getId(), userId, used(price));
        // and the voucher, if pricing used it (409 VOUCHER_USED rolls it back)
        if (price.voucherStatus() == PricingResult.VoucherStatus.APPLIED) {
            voucherUsageService.claim(priced.voucher().offer().redemptionId(), order.getId(), now);
            order.setRewardRedemptionId(priced.voucher().offer().redemptionId());
        }

        // 7. the payment, PENDING; KHQR gets its code here (generated locally, no network in this transaction)
        PaymentView payment = paymentService.createForOrder(order.getId(), order.getOrderNo(), request.paymentMethod().name(),
                order.getTotalAmount(), order.getExpiresAt());

        // 8. clear the cart, tell listeners (they run after commit)
        cart.clear();
        events.publishEvent(new OrderPlacedEvent(order.getId()));

        // 9.
        return toResponse(order, products, CustomerPaymentResponse.of(payment, now));
    }

    private Order newOrder(Long userId, CheckoutRequest request, AddressSnapshot address, DeliveryQuote quote,
                           PricingResult price, Instant now, boolean khqr) {
        Order order = new Order();
        order.setUserId(userId);
        order.setPaymentMethod(request.paymentMethod());
        order.setStatus(khqr ? OrderStatus.PENDING_PAYMENT : OrderStatus.CONFIRMED);
        order.setExpiresAt(khqr ? now.plus(paymentTimeout) : null);

        order.setDeliveryType(DeliveryType.valueOf(address.deliveryType()));
        order.setReceiverName(address.receiverName());
        order.setReceiverPhone(address.phone());
        order.setProvince(address.province());
        order.setShippingAddress(address.singleLine());
        order.setShippingLatitude(address.latitude());
        order.setShippingLongitude(address.longitude());
        order.setShippingLandmark(address.landmark());
        if (quote.company() != null) {
            order.setDeliveryCompanyId(quote.company().id());
            order.setDeliveryCompanyName(quote.company().name());
            order.setCourierBranch(address.courierBranch());
        }

        order.setSubtotal(price.subtotal());
        order.setProductDiscount(price.productDiscount());
        order.setOrderDiscount(price.orderDiscount());
        order.setRewardDiscount(price.rewardDiscount());
        order.setDeliveryFee(price.deliveryFee());
        order.setTotalAmount(price.total());
        order.setNote(StringUtils.hasText(request.note()) ? request.note().trim() : null);
        return order;
    }

    private static List<UsedPromotion> used(PricingResult price) {
        return price.appliedOffers().stream()
                .map(offer -> new UsedPromotion(offer.offerId(), offer.level().name(), offer.discountAmount()))
                .toList();
    }

    private static OrderItem newItem(PricingResult.Line line, SellableProduct product) {
        OrderItem item = new OrderItem();
        item.setProductId(line.productId());
        item.setProductName(product.name());
        item.setSku(product.sku());
        item.setQuantity(line.quantity());
        item.setFreeQuantity(line.freeQuantity());
        item.setUnitPrice(line.unitPrice());
        item.setDiscountAmount(line.discountAmount());
        item.setLineTotal(line.lineTotal());
        return item;
    }

    /**
     * One {@link StockService#reserve} call per product, in product id order (so concurrent checkouts can't
     * deadlock), so a shortage can name the product. The failure has already marked the transaction for rollback.
     */
    private void reserve(Order order, Map<Long, SellableProduct> products, Long userId) {
        Map<Long, Integer> quantities = new TreeMap<>();
        order.getItems().forEach(item -> quantities.merge(item.getProductId(), item.stockQuantity(), Integer::sum));
        quantities.forEach((productId, qty) -> {
            try {
                stockService.reserve(Map.of(productId, qty), order.getId(), userId);
            } catch (ConflictException e) {
                if (e.getErrorCode() != ErrorCode.INSUFFICIENT_STOCK) {
                    throw e;
                }
                throw new ConflictException(ErrorCode.INSUFFICIENT_STOCK,
                        "Not enough stock for " + products.get(productId).name());
            }
        });
    }

    private static CheckoutResponse toResponse(Order order, Map<Long, SellableProduct> products,
                                               CustomerPaymentResponse payment) {
        List<CheckoutResponse.Line> lines = order.getItems().stream()
                .map(item -> new CheckoutResponse.Line(products.get(item.getProductId()).publicId(),
                        item.getProductName(), item.getSku(), item.getQuantity(), item.getFreeQuantity(),
                        item.getUnitPrice(), item.getDiscountAmount(), item.getLineTotal()))
                .toList();
        return new CheckoutResponse(order.getPublicId(), order.getOrderNo(), order.getStatus(),
                order.getPaymentMethod(), order.getDeliveryType(), order.getDeliveryCompanyName(), lines,
                order.getSubtotal(), order.getProductDiscount(), order.getOrderDiscount(), order.getRewardDiscount(),
                order.getDeliveryFee(), order.getTotalAmount(), order.getExpiresAt(), order.getCreatedAt(), payment);
    }
}
