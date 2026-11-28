package com.psar.order.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.psar.catalog.entity.Category;
import com.psar.catalog.entity.Product;
import com.psar.delivery.entity.DeliveryCompany;
import com.psar.loyalty.entity.RedemptionStatus;
import com.psar.loyalty.entity.RewardRedemption;
import com.psar.order.entity.Order;
import com.psar.order.entity.OrderStatus;
import com.psar.order.entity.PaymentMethod;
import com.psar.order.repository.OrderRepository;
import com.psar.order.service.delivery.DeliveryQuoteService;
import com.psar.order.service.orders.OrderWorkflow;
import com.psar.promotion.entity.Promotion;
import com.psar.promotion.entity.PromotionScope;
import com.psar.promotion.entity.PromotionType;
import com.psar.subscription.entity.SubscriptionPlan;
import com.psar.subscription.service.MembershipService;
import com.psar.support.CatalogFixtures;
import com.psar.support.IntegrationTest;
import com.psar.support.LoyaltyFixtures;
import com.psar.support.OrderFixtures;
import com.psar.support.PromotionFixtures;
import com.psar.support.SubscriptionFixtures;
import com.psar.support.TestAuth;
import com.psar.user.entity.Address;
import com.psar.user.entity.User;
import com.psar.user.service.AddressLookupService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Member benefits through the quote, checkout, order detail and delivery (task/task8.md "Benefit rules"). Every
 * member is a new customer (a member stays one in the shared database); members-only coupons keep other tests'
 * totals unchanged, and automatic promotions are deactivated after each test.
 */
class CheckoutMemberControllerTest extends IntegrationTest {

    @Autowired
    private CatalogFixtures catalog;
    @Autowired
    private OrderFixtures orders;
    @Autowired
    private PromotionFixtures promotions;
    @Autowired
    private LoyaltyFixtures loyalty;
    @Autowired
    private SubscriptionFixtures subscriptions;
    @Autowired
    private MembershipService membershipService;
    @Autowired
    private OrderRepository orderRepository;
    @Autowired
    private OrderWorkflow workflow;
    @Autowired
    private DeliveryQuoteService deliveryQuoteService;
    @Autowired
    private AddressLookupService addressLookupService;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private JdbcTemplate jdbc;

    // ---- free city delivery -------------------------------------------------------------------------

    @Test
    void checkout_memberCity_freeDeliveryAndMemberOrder() throws Exception {
        Product product = catalog.product(catalog.category("Member city"), "Member city rice", "10.00", 10, 0);
        User member = orders.customer();
        subscriptions.member(member);
        Address address = orders.cityAddress(member);
        BigDecimal fee = fee(member, address, PaymentMethod.CASH_ON_DELIVERY);
        assertThat(fee).as("CITY fee in the first band").isPositive();
        orders.cart(member, Map.of(product, 2));

        JsonNode quote = body(quote(member, address, null, null).andExpect(status().isOk()));
        assertThat(quote.get("deliveryFee").decimalValue()).isEqualByComparingTo("0");
        assertThat(quote.get("total").decimalValue()).isEqualByComparingTo("20.00");
        JsonNode section = quote.get("member");
        assertThat(section.get("member").asBoolean()).isTrue();
        assertThat(section.get("planName").asText()).isEqualTo("Monthly");
        assertThat(Instant.parse(section.get("memberUntil").asText()))
                .isEqualTo(membershipService.membership(member.getId(), clock.instant()).memberUntil());
        assertThat(section.get("freeDelivery").asBoolean()).isTrue();
        assertThat(section.get("saving").decimalValue()).isEqualByComparingTo(fee);

        JsonNode placed = body(checkout(member, address, PaymentMethod.CASH_ON_DELIVERY, null, null)
                .andExpect(status().isCreated()));
        assertThat(placed.get("deliveryFee").decimalValue()).isEqualByComparingTo("0");
        assertThat(placed.get("totalAmount").decimalValue()).isEqualByComparingTo("20.00");
        Order order = order(placed);
        assertThat(order.isMemberOrder()).isTrue();
        assertThat(order.getDeliveryFee()).isEqualByComparingTo("0");

        mockMvc.perform(get("/api/orders/{id}", order.getPublicId()).with(TestAuth.as(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.memberOrder").value(true))
                .andExpect(jsonPath("$.freeMemberDelivery").value(true))
                .andExpect(jsonPath("$.money.deliveryFee").value(0.0));
        mockMvc.perform(get("/api/admin/orders/{id}", order.getPublicId()).with(TestAuth.as(catalog.manager())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.memberOrder").value(true))
                .andExpect(jsonPath("$.freeMemberDelivery").value(true));
    }

    @Test
    void checkout_memberProvince_feeCharged() throws Exception {
        Product product = catalog.product(catalog.category("Member province"), "Member province tea", "10.00", 10,
                0);
        User member = orders.customer();
        subscriptions.member(member);
        DeliveryCompany company = orders.deliveryCompany("2.50");
        Address address = orders.provinceAddress(member, company);
        orders.cart(member, Map.of(product, 1));

        JsonNode quote = body(quote(member, address, null, null, PaymentMethod.KHQR).andExpect(status().isOk()));
        assertThat(quote.get("deliveryFee").decimalValue()).isEqualByComparingTo("2.50");
        assertThat(quote.get("member").get("member").asBoolean()).isTrue();
        assertThat(quote.get("member").get("freeDelivery").asBoolean()).isFalse();
        assertThat(quote.get("member").get("saving").decimalValue()).isEqualByComparingTo("0");

        JsonNode placed = body(checkout(member, address, PaymentMethod.KHQR, null, null)
                .andExpect(status().isCreated()));
        assertThat(placed.get("deliveryFee").decimalValue()).isEqualByComparingTo("2.50");
        assertThat(placed.get("totalAmount").decimalValue()).isEqualByComparingTo("12.50");
        Order order = order(placed);
        assertThat(order.isMemberOrder()).isTrue();
        mockMvc.perform(get("/api/orders/{id}", order.getPublicId()).with(TestAuth.as(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.memberOrder").value(true))
                .andExpect(jsonPath("$.freeMemberDelivery").value(false));
    }

    @Test
    void checkout_planWithoutFreeDelivery_feeCharged() throws Exception {
        Product product = catalog.product(catalog.category("Member no free"), "No free rice", "10.00", 10, 0);
        SubscriptionPlan plan = subscriptions.plan(1, "2.00", false);
        User member = orders.customer();
        subscriptions.member(member, plan);
        Address address = orders.cityAddress(member);
        BigDecimal fee = fee(member, address, PaymentMethod.CASH_ON_DELIVERY);
        orders.cart(member, Map.of(product, 1));

        JsonNode quote = body(quote(member, address, null, null).andExpect(status().isOk()));
        assertThat(quote.get("member").get("member").asBoolean()).isTrue();
        assertThat(quote.get("member").get("planName").asText()).isEqualTo(plan.getName());
        assertThat(quote.get("member").get("freeDelivery").asBoolean()).isFalse();

        JsonNode placed = body(checkout(member, address, PaymentMethod.CASH_ON_DELIVERY, null, null)
                .andExpect(status().isCreated()));
        assertThat(placed.get("deliveryFee").decimalValue()).isEqualByComparingTo(fee);
        assertThat(placed.get("totalAmount").decimalValue()).isEqualByComparingTo(new BigDecimal("10.00").add(fee));
        Order order = order(placed);
        assertThat(order.isMemberOrder()).isTrue();
        mockMvc.perform(get("/api/orders/{id}", order.getPublicId()).with(TestAuth.as(member)))
                .andExpect(jsonPath("$.freeMemberDelivery").value(false));
    }

    @Test
    void quote_notMember_memberSectionEmpty() throws Exception {
        Product product = catalog.product(catalog.category("Member none"), "Plain rice", "10.00", 10, 0);
        User customer = orders.customer();
        Address address = orders.cityAddress(customer);
        BigDecimal fee = fee(customer, address, PaymentMethod.CASH_ON_DELIVERY);
        orders.cart(customer, Map.of(product, 1));

        JsonNode quote = body(quote(customer, address, null, null).andExpect(status().isOk()));

        assertThat(quote.get("deliveryFee").decimalValue()).isEqualByComparingTo(fee);
        JsonNode section = quote.get("member");
        assertThat(section.get("member").asBoolean()).isFalse();
        assertThat(section.get("planName").isNull()).isTrue();
        assertThat(section.get("memberUntil").isNull()).isTrue();
        assertThat(section.get("freeDelivery").asBoolean()).isFalse();
        assertThat(section.get("saving").decimalValue()).isEqualByComparingTo("0");

        Order order = order(body(checkout(customer, address, PaymentMethod.CASH_ON_DELIVERY, null, null)
                .andExpect(status().isCreated())));
        mockMvc.perform(get("/api/orders/{id}", order.getPublicId()).with(TestAuth.as(customer)))
                .andExpect(jsonPath("$.memberOrder").value(false))
                .andExpect(jsonPath("$.freeMemberDelivery").value(false));
    }

    // ---- free delivery promotions, coupons and vouchers for members ---------------------------------

    @Test
    void checkout_memberWithFreeDeliveryPromotion_otherOrderOfferWins() throws Exception {
        Product product = catalog.product(catalog.category("Member promo"), "Member promo rice", "20.00", 10, 0);
        Promotion freeDelivery = promotions.freeDelivery(null);
        Promotion tenPercent = promotions.orderPercentage("10", null);
        User member = orders.customer();
        subscriptions.member(member);
        Address address = orders.cityAddress(member);
        orders.cart(member, Map.of(product, 1));

        JsonNode quote = body(quote(member, address, null, null).andExpect(status().isOk()));
        assertThat(quote.get("promotions")).extracting(n -> n.get("name").asText())
                .containsExactly(tenPercent.getName());

        JsonNode placed = body(checkout(member, address, PaymentMethod.CASH_ON_DELIVERY, null, null)
                .andExpect(status().isCreated()));
        assertThat(placed.get("orderDiscount").decimalValue()).isEqualByComparingTo("2.00");
        assertThat(placed.get("deliveryFee").decimalValue()).isEqualByComparingTo("0");
        assertThat(placed.get("totalAmount").decimalValue()).isEqualByComparingTo("18.00");
        assertThat(promotions.usedCount(freeDelivery)).as("gave nothing, so not used").isZero();
        assertThat(promotions.usedCount(tenPercent)).isEqualTo(1);
    }

    @Test
    void checkout_memberFreeDeliveryCoupon_quoteExplainsCheckout422() throws Exception {
        Product product = catalog.product(catalog.category("Member fd coupon"), "Fd coupon rice", "8.00", 10, 0);
        String code = promotions.uniqueCode("MFD");
        Promotion coupon = promotions.save(PromotionType.FREE_DELIVERY, PromotionScope.ORDER,
                p -> p.setCouponCode(code));
        User member = orders.customer();
        subscriptions.member(member);
        Address address = orders.cityAddress(member);
        orders.cart(member, Map.of(product, 1));

        JsonNode quote = body(quote(member, address, code, null).andExpect(status().isOk()));
        assertThat(quote.get("coupon").get("applied").asBoolean()).isFalse();
        assertThat(quote.get("coupon").get("reason").asText())
                .isEqualTo("Coupon " + code + " gives nothing off: delivery on this order is already free for "
                        + "members");
        assertThat(quote.get("total").decimalValue()).isEqualByComparingTo("8.00");

        checkout(member, address, PaymentMethod.CASH_ON_DELIVERY, code, null)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("COUPON_INVALID"))
                .andExpect(jsonPath("$.message").value(quote.get("coupon").get("reason").asText()));
        assertThat(orderCount(member)).isZero();
        assertThat(promotions.usedCount(coupon)).isZero();

        // the same coupon still works for someone who pays for delivery
        User other = orders.customer();
        Address otherAddress = orders.cityAddress(other);
        orders.cart(other, Map.of(product, 1));
        JsonNode placed = body(checkout(other, otherAddress, PaymentMethod.CASH_ON_DELIVERY, code, null)
                .andExpect(status().isCreated()));
        assertThat(placed.get("deliveryFee").decimalValue()).isEqualByComparingTo("0");
    }

    @Test
    void checkout_memberFreeDeliveryVoucher_quoteExplainsCheckout422() throws Exception {
        Product product = catalog.product(catalog.category("Member fd voucher"), "Fd voucher rice", "8.00", 10, 0);
        User member = orders.customer();
        subscriptions.member(member);
        Address address = orders.cityAddress(member);
        RewardRedemption voucher = loyalty.voucher(member, loyalty.freeDeliveryReward(100));
        orders.cart(member, Map.of(product, 1));

        JsonNode quote = body(quote(member, address, null, voucher.getVoucherCode()).andExpect(status().isOk()));
        assertThat(quote.get("voucher").get("applied").asBoolean()).isFalse();
        assertThat(quote.get("voucher").get("reason").asText())
                .isEqualTo("Voucher " + voucher.getVoucherCode() + " gives nothing off: delivery on this order is "
                        + "already free for members");

        checkout(member, address, PaymentMethod.CASH_ON_DELIVERY, null, voucher.getVoucherCode())
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("VOUCHER_INVALID"));
        assertThat(orderCount(member)).isZero();
        assertThat(loyalty.reload(voucher).getStatus()).isEqualTo(RedemptionStatus.AVAILABLE);
    }

    // ---- members-only promotions ---------------------------------------------------------------------

    @Test
    void checkout_membersOnlyCoupon_nonMember422() throws Exception {
        Product product = catalog.product(catalog.category("Members coupon"), "Members coupon tea", "10.00", 10,
                0);
        String code = promotions.uniqueCode("MEMB");
        Promotion coupon = promotions.save(PromotionType.FIXED_AMOUNT, PromotionScope.ORDER, p -> {
            p.setCouponCode(code);
            p.setDiscountValue(new BigDecimal("3.00"));
            p.setMembersOnly(true);
        });
        User customer = orders.customer();
        Address address = orders.cityAddress(customer);
        orders.cart(customer, Map.of(product, 1));

        checkout(customer, address, PaymentMethod.CASH_ON_DELIVERY, code, null)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("COUPON_INVALID"))
                .andExpect(jsonPath("$.message").value("Coupon " + code + " is for members only"));
        assertThat(orderCount(customer)).isZero();

        User member = orders.customer();
        subscriptions.member(member);
        Address memberAddress = orders.cityAddress(member);
        orders.cart(member, Map.of(product, 1));
        JsonNode placed = body(checkout(member, memberAddress, PaymentMethod.CASH_ON_DELIVERY, code, null)
                .andExpect(status().isCreated()));
        assertThat(placed.get("orderDiscount").decimalValue()).isEqualByComparingTo("3.00");
        assertThat(placed.get("totalAmount").decimalValue()).isEqualByComparingTo("7.00");
        assertThat(promotions.usedCount(coupon)).isEqualTo(1);
    }

    @Test
    void checkout_membersOnlyAutomatic_appliesToMemberOnly() throws Exception {
        Product product = catalog.product(catalog.category("Members auto"), "Members auto tea", "10.00", 10, 0);
        Promotion membersOnly = promotions.save(PromotionType.PERCENTAGE, PromotionScope.PRODUCTS, p -> {
            p.setDiscountValue(new BigDecimal("20"));
            p.addProductTarget(product.getId());
            p.setMembersOnly(true);
        });
        User member = orders.customer();
        subscriptions.member(member);
        User customer = orders.customer();
        orders.cart(member, Map.of(product, 1));
        orders.cart(customer, Map.of(product, 1));

        JsonNode memberQuote = body(quote(member, orders.cityAddress(member), null, null)
                .andExpect(status().isOk()));
        JsonNode otherQuote = body(quote(customer, orders.cityAddress(customer), null, null)
                .andExpect(status().isOk()));

        assertThat(memberQuote.get("productDiscount").decimalValue()).isEqualByComparingTo("2.00");
        assertThat(memberQuote.get("lines").get(0).get("promotionName").asText()).isEqualTo(membersOnly.getName());
        assertThat(otherQuote.get("productDiscount").decimalValue()).isEqualByComparingTo("0");
    }

    // ---- member points -----------------------------------------------------------------------------

    @Test
    void deliver_memberOrder_memberPoints() throws Exception {
        Product product = catalog.product(catalog.category("Member points"), "Member points tea", "60.00", 10, 0);
        User member = orders.customer();
        subscriptions.member(member);
        Address address = orders.cityAddress(member);
        orders.cart(member, Map.of(product, 1));
        Order order = order(body(checkout(member, address, PaymentMethod.CASH_ON_DELIVERY, null, null)
                .andExpect(status().isCreated())));

        deliver(order);

        // $60.00, free delivery: 60.00 ≥ 50.00 → member_points 2 (a non-member gets 1)
        assertThat(orderRepository.findById(order.getId()).orElseThrow().getPointsEarned()).isEqualTo(2);
        assertThat(loyalty.balance(member)).isEqualTo(2);
    }

    @Test
    void deliver_membershipEndedAfterCheckout_stillMemberPoints() throws Exception {
        Product product = catalog.product(catalog.category("Member points ended"), "Ended points tea", "60.00", 10,
                0);
        User member = orders.customer();
        Instant now = clock.instant();
        subscriptions.member(member, subscriptions.monthly(), now.minus(Duration.ofDays(29)),
                now.plus(Duration.ofHours(1)));
        Address address = orders.cityAddress(member);
        orders.cart(member, Map.of(product, 1));
        Order order = order(body(checkout(member, address, PaymentMethod.CASH_ON_DELIVERY, null, null)
                .andExpect(status().isCreated())));

        clock.advance(Duration.ofHours(2));
        assertThat(membershipService.isMember(member.getId(), clock.instant())).isFalse();
        deliver(order);

        Order delivered = orderRepository.findById(order.getId()).orElseThrow();
        assertThat(delivered.isMemberOrder()).isTrue();
        assertThat(delivered.getPointsEarned()).isEqualTo(2);
    }

    @Test
    void deliver_notMember_normalPoints() throws Exception {
        Product product = catalog.product(catalog.category("Points non member"), "Non member tea", "60.00", 10, 0);
        User customer = orders.customer();
        Address address = orders.cityAddress(customer);
        orders.cart(customer, Map.of(product, 1));
        Order order = order(body(checkout(customer, address, PaymentMethod.CASH_ON_DELIVERY, null, null)
                .andExpect(status().isCreated())));

        deliver(order);

        assertThat(orderRepository.findById(order.getId()).orElseThrow().getPointsEarned()).isEqualTo(1);
    }

    // ---- quote = checkout ---------------------------------------------------------------------------

    @Test
    void quote_matchesCheckoutTotal_memberWithCouponAndVoucher() throws Exception {
        Category category = catalog.category("Member quote equals checkout");
        Product coffee = catalog.product(category, "Member match coffee", "7.35", 10, 0);
        Product noodles = catalog.product(category, "Member match noodles", "1.20", 10, 0);
        promotions.percentageOnProducts("15", coffee);
        promotions.save(PromotionType.PERCENTAGE, PromotionScope.PRODUCTS, p -> {
            p.setDiscountValue(new BigDecimal("20"));
            p.addProductTarget(coffee.getId());
            p.setMembersOnly(true);
        });
        promotions.buyXGetY(2, 1, noodles);
        String code = promotions.uniqueCode("MMATCH");
        promotions.coupon(code, "2.00", "10.00", null, null);
        User member = orders.customer();
        subscriptions.member(member);
        Address address = orders.cityAddress(member);
        BigDecimal fee = fee(member, address, PaymentMethod.CASH_ON_DELIVERY);
        RewardRedemption voucher = loyalty.voucher(member, loyalty.discountReward(100, "5.00", null));
        Map<Product, Integer> lines = new LinkedHashMap<>();
        lines.put(coffee, 3);
        lines.put(noodles, 3);
        orders.cart(member, lines);

        JsonNode quote = body(quote(member, address, code, voucher.getVoucherCode()).andExpect(status().isOk()));
        assertThat(quote.get("coupon").get("applied").asBoolean()).isTrue();
        assertThat(quote.get("voucher").get("applied").asBoolean()).isTrue();
        assertThat(quote.get("member").get("saving").decimalValue()).isEqualByComparingTo(fee);

        JsonNode placed = body(checkout(member, address, PaymentMethod.CASH_ON_DELIVERY, code,
                voucher.getVoucherCode()).andExpect(status().isCreated()));

        for (String field : List.of("subtotal", "productDiscount", "orderDiscount", "rewardDiscount",
                "deliveryFee")) {
            assertThat(placed.get(field).decimalValue()).as(field)
                    .isEqualByComparingTo(quote.get(field).decimalValue());
        }
        assertThat(placed.get("totalAmount").decimalValue()).isEqualByComparingTo(quote.get("total").decimalValue());
        // 22.05 + 3.60 = 25.65; members-only 20% on coffee 4.41 (beats 15%) + noodles 1.20 = 5.61; coupon 2.00;
        // voucher 5.00; delivery free → 13.04
        assertThat(placed.get("subtotal").decimalValue()).isEqualByComparingTo("25.65");
        assertThat(placed.get("productDiscount").decimalValue()).isEqualByComparingTo("5.61");
        assertThat(placed.get("orderDiscount").decimalValue()).isEqualByComparingTo("2.00");
        assertThat(placed.get("rewardDiscount").decimalValue()).isEqualByComparingTo("5.00");
        assertThat(placed.get("deliveryFee").decimalValue()).isEqualByComparingTo("0");
        assertThat(placed.get("totalAmount").decimalValue()).isEqualByComparingTo("13.04");
        assertThat(order(placed).isMemberOrder()).isTrue();
    }

    // ---- helpers -----------------------------------------------------------------------------------

    /** CONFIRMED (COD) → PROCESSING → OUT_FOR_DELIVERY (with a driver) → DELIVERED, as staff would. */
    private void deliver(Order placed) {
        User driver = orders.driver();
        new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
            Order order = workflow.lock(placed.getPublicId());
            workflow.move(order, OrderStatus.PROCESSING, null, null);
            order.setAssignedStaffId(driver.getId());
            order.setAssignedAt(clock.instant());
            workflow.move(order, OrderStatus.OUT_FOR_DELIVERY, null, null);
            workflow.move(order, OrderStatus.DELIVERED, null, null);
        });
    }

    /** The fee the quote gives for this address before member benefits. */
    private BigDecimal fee(User customer, Address address, PaymentMethod method) {
        return deliveryQuoteService.quote(addressLookupService.requireOwned(customer.getId(), address.getPublicId()),
                method).fee();
    }

    private ResultActions quote(User customer, Address address, String couponCode, String voucherCode)
            throws Exception {
        return quote(customer, address, couponCode, voucherCode, PaymentMethod.CASH_ON_DELIVERY);
    }

    private ResultActions quote(User customer, Address address, String couponCode, String voucherCode,
                                PaymentMethod method) throws Exception {
        var request = get("/api/checkout/quote").with(TestAuth.as(customer))
                .param("addressPublicId", address.getPublicId().toString())
                .param("paymentMethod", method.name());
        if (couponCode != null) {
            request.param("couponCode", couponCode);
        }
        if (voucherCode != null) {
            request.param("voucherCode", voucherCode);
        }
        return mockMvc.perform(request);
    }

    private ResultActions checkout(User customer, Address address, PaymentMethod method, String couponCode,
                                   String voucherCode) throws Exception {
        Map<String, Object> request = new HashMap<>();
        request.put("addressPublicId", address.getPublicId());
        request.put("paymentMethod", method);
        if (couponCode != null) {
            request.put("couponCode", couponCode);
        }
        if (voucherCode != null) {
            request.put("voucherCode", voucherCode);
        }
        return mockMvc.perform(post("/api/checkout").with(TestAuth.as(customer))
                .contentType(MediaType.APPLICATION_JSON).content(json(request)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return objectMapper.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private Order order(JsonNode checkoutBody) {
        return orderRepository.findByPublicId(UUID.fromString(checkoutBody.get("publicId").asText())).orElseThrow();
    }

    private long orderCount(User customer) {
        return jdbc.queryForObject("select count(*) from orders where user_id = ?", Long.class, customer.getId());
    }
}
