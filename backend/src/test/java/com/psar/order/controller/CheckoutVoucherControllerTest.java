package com.psar.order.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.psar.catalog.entity.Category;
import com.psar.catalog.entity.Product;
import com.psar.loyalty.entity.RedemptionStatus;
import com.psar.loyalty.entity.Reward;
import com.psar.loyalty.entity.RewardRedemption;
import com.psar.loyalty.repository.RewardRedemptionRepository;
import com.psar.order.entity.Order;
import com.psar.order.entity.OrderStatus;
import com.psar.order.entity.PaymentMethod;
import com.psar.order.job.OrderExpiryJob;
import com.psar.order.repository.OrderRepository;
import com.psar.order.service.orders.OrderWorkflow;
import com.psar.promotion.entity.Promotion;
import com.psar.promotion.entity.PromotionScope;
import com.psar.promotion.entity.PromotionType;
import com.psar.support.CatalogFixtures;
import com.psar.support.IntegrationTest;
import com.psar.support.LoyaltyFixtures;
import com.psar.support.OrderFixtures;
import com.psar.support.PromotionFixtures;
import com.psar.support.TestAuth;
import com.psar.user.entity.Address;
import com.psar.user.entity.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Reward vouchers in the quote, checkout, order detail, cancel, expiry and refund (task/task7.md "Voucher rules").
 * Automatic promotions are product-targeted and free delivery comes from a coupon, so other tests' totals never
 * change.
 */
class CheckoutVoucherControllerTest extends IntegrationTest {

    @Autowired
    private CatalogFixtures catalog;

    @Autowired
    private OrderFixtures orders;

    @Autowired
    private PromotionFixtures promotions;

    @Autowired
    private LoyaltyFixtures loyalty;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private RewardRedemptionRepository redemptionRepository;

    @Autowired
    private OrderExpiryJob expiryJob;

    @Autowired
    private OrderWorkflow workflow;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbc;

    // ---- quote --------------------------------------------------------------------------------------

    @Test
    void quote_voucherOtherCustomer_200NotFoundReason() throws Exception {
        Product product = catalog.product(catalog.category("Voucher other"), "Other tea", "10.00", 10, 0);
        User owner = orders.customer();
        RewardRedemption voucher = loyalty.voucher(owner, loyalty.discountReward(100, "2.00", null));
        User customer = orders.customer();
        Address address = orders.cityAddress(customer);
        orders.cart(customer, Map.of(product, 1));

        JsonNode body = body(quote(customer, address, null, voucher.getVoucherCode()).andExpect(status().isOk()));

        JsonNode section = body.get("voucher");
        assertThat(section.get("code").asText()).isEqualTo(voucher.getVoucherCode());
        assertThat(section.get("applied").asBoolean()).isFalse();
        assertThat(section.get("reason").asText()).isEqualTo("Voucher " + voucher.getVoucherCode() + " was not found");
        assertThat(section.get("rewardName").isNull()).isTrue();
        assertThat(body.get("rewardDiscount").decimalValue()).isEqualByComparingTo("0");
    }

    @Test
    void quote_voucherLowerCase_appliedAndDiscounted() throws Exception {
        Product product = catalog.product(catalog.category("Voucher case"), "Case tea", "10.00", 10, 0);
        User customer = orders.customer();
        Address address = orders.cityAddress(customer);
        Reward reward = loyalty.discountReward(100, "2.50", null);
        RewardRedemption voucher = loyalty.voucher(customer, reward);
        orders.cart(customer, Map.of(product, 1));

        JsonNode body = body(quote(customer, address, null, "  " + voucher.getVoucherCode().toLowerCase() + " ")
                .andExpect(status().isOk()));

        assertThat(body.get("voucher").get("applied").asBoolean()).isTrue();
        assertThat(body.get("voucher").get("reason").isNull()).isTrue();
        assertThat(body.get("voucher").get("rewardName").asText()).isEqualTo(reward.getName());
        assertThat(body.get("rewardDiscount").decimalValue()).isEqualByComparingTo("2.50");
        assertThat(body.get("total").decimalValue())
                .isEqualByComparingTo(new BigDecimal("7.50").add(body.get("deliveryFee").decimalValue()));
    }

    @Test
    void quote_voucherUsedOrExpired_200WithReason() throws Exception {
        Product product = catalog.product(catalog.category("Voucher states"), "State tea", "10.00", 10, 0);
        User customer = orders.customer();
        Address address = orders.cityAddress(customer);
        Reward reward = loyalty.discountReward(100, "1.00", null);
        RewardRedemption used = loyalty.voucher(customer, reward);
        loyalty.markUsed(used, orders.order(customer, address, PaymentMethod.CASH_ON_DELIVERY, OrderStatus.CONFIRMED,
                Map.of(product, 1)));
        RewardRedemption expired = loyalty.voucher(customer, reward);
        loyalty.markExpired(expired);
        RewardRedemption pastDate = loyalty.voucher(customer, reward, clock.instant().minus(Duration.ofMinutes(1)));
        orders.cart(customer, Map.of(product, 1));

        assertThat(quoteVoucher(customer, address, used).get("reason").asText()).endsWith("has already been used");
        assertThat(quoteVoucher(customer, address, expired).get("reason").asText()).endsWith("has expired");
        assertThat(quoteVoucher(customer, address, pastDate).get("reason").asText()).endsWith("has expired");
    }

    @Test
    void quote_noVoucher_voucherSectionNull() throws Exception {
        Product product = catalog.product(catalog.category("Voucher none"), "None tea", "1.00", 10, 0);
        User customer = orders.customer();
        Address address = orders.cityAddress(customer);
        orders.cart(customer, Map.of(product, 1));

        quote(customer, address, null, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.voucher").doesNotExist());
    }

    @Test
    void quote_freeProductNotInCart_200NeedsProductReason() throws Exception {
        Category category = catalog.category("Voucher free product missing");
        Product inCart = catalog.product(category, "In cart tea", "3.00", 10, 0);
        Product free = catalog.product(category, "Free tea", "2.00", 10, 0);
        User customer = orders.customer();
        Address address = orders.cityAddress(customer);
        Reward reward = loyalty.freeProductReward(100, free);
        RewardRedemption voucher = loyalty.voucher(customer, reward);
        orders.cart(customer, Map.of(inCart, 1));

        JsonNode section = quoteVoucher(customer, address, voucher);

        assertThat(section.get("applied").asBoolean()).isFalse();
        assertThat(section.get("reason").asText())
                .isEqualTo("Voucher " + voucher.getVoucherCode() + " (" + reward.getName() + ") needs its product "
                        + "in your cart");
    }

    // ---- checkout -----------------------------------------------------------------------------------

    @Test
    void checkout_voucherNoBenefit_422NothingSaved() throws Exception {
        Product product = catalog.product(catalog.category("Voucher no benefit"), "No benefit rice", "6.00", 10, 0);
        String couponCode = promotions.uniqueCode("FREESHIP");
        Promotion freeShipping = promotions.save(PromotionType.FREE_DELIVERY, PromotionScope.ORDER,
                p -> p.setCouponCode(couponCode));
        User customer = orders.customer();
        Address address = orders.cityAddress(customer);
        RewardRedemption voucher = loyalty.voucher(customer, loyalty.freeDeliveryReward(100));
        orders.cart(customer, Map.of(product, 1));

        JsonNode quote = body(quote(customer, address, couponCode, voucher.getVoucherCode())
                .andExpect(status().isOk()));
        assertThat(quote.get("deliveryFee").decimalValue()).isEqualByComparingTo("0");
        assertThat(quote.get("voucher").get("reason").asText())
                .isEqualTo("Voucher " + voucher.getVoucherCode() + " gives nothing off: delivery on this order is "
                        + "already free");

        checkout(customer, address, PaymentMethod.CASH_ON_DELIVERY, couponCode, voucher.getVoucherCode())
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("VOUCHER_INVALID"));

        assertThat(orderCount(customer)).isZero();
        assertThat(catalog.quantityOf(product)).isEqualTo(10);
        assertThat(promotions.usedCount(freeShipping)).isZero();
        assertThat(loyalty.reload(voucher).getStatus()).isEqualTo(RedemptionStatus.AVAILABLE);
        assertThat(cartLines(customer)).isEqualTo(1);
    }

    @Test
    void checkout_voucherNotFound_422() throws Exception {
        Product product = catalog.product(catalog.category("Voucher unknown"), "Unknown rice", "6.00", 10, 0);
        User customer = orders.customer();
        Address address = orders.cityAddress(customer);
        orders.cart(customer, Map.of(product, 1));

        checkout(customer, address, PaymentMethod.CASH_ON_DELIVERY, null, "nope-1234")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("VOUCHER_INVALID"))
                .andExpect(jsonPath("$.message").value("Voucher NOPE-1234 was not found"));
        assertThat(orderCount(customer)).isZero();
    }

    @Test
    void checkout_discountVoucher_usedAndSnapshotted() throws Exception {
        Product product = catalog.product(catalog.category("Voucher used"), "Used beans", "10.00", 10, 0);
        User customer = orders.customer();
        Address address = orders.cityAddress(customer);
        Reward reward = loyalty.discountReward(100, "3.00", null);
        RewardRedemption voucher = loyalty.voucher(customer, reward);
        orders.cart(customer, Map.of(product, 2));

        JsonNode placed = body(checkout(customer, address, PaymentMethod.CASH_ON_DELIVERY, null,
                voucher.getVoucherCode()).andExpect(status().isCreated()));

        assertThat(placed.get("rewardDiscount").decimalValue()).isEqualByComparingTo("3.00");
        assertThat(placed.get("totalAmount").decimalValue())
                .isEqualByComparingTo(new BigDecimal("17.00").add(placed.get("deliveryFee").decimalValue()));
        Order order = order(placed);
        assertThat(order.getRewardRedemptionId()).isEqualTo(voucher.getId());
        assertThat(order.getRewardDiscount()).isEqualByComparingTo("3.00");
        RewardRedemption after = loyalty.reload(voucher);
        assertThat(after.getStatus()).isEqualTo(RedemptionStatus.USED);
        assertThat(after.getUsedOrderId()).isEqualTo(order.getId());

        mockMvc.perform(get("/api/orders/{id}", order.getPublicId()).with(TestAuth.as(customer)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.voucher.code").value(voucher.getVoucherCode()))
                .andExpect(jsonPath("$.voucher.rewardName").value(reward.getName()))
                .andExpect(jsonPath("$.voucher.rewardType").value("DISCOUNT_VOUCHER"))
                .andExpect(jsonPath("$.voucher.discountAmount").value(3.00))
                .andExpect(jsonPath("$.voucher.released").value(false))
                .andExpect(jsonPath("$.voucher.id").doesNotExist())
                .andExpect(jsonPath("$.money.rewardDiscount").value(3.00));
        mockMvc.perform(get("/api/admin/orders/{id}", order.getPublicId()).with(TestAuth.as(catalog.manager())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.voucher.code").value(voucher.getVoucherCode()))
                .andExpect(jsonPath("$.voucher.rewardName").value(reward.getName()));

        // the same voucher can't pay for a second order
        orders.cart(customer, Map.of(product, 1));
        checkout(customer, address, PaymentMethod.CASH_ON_DELIVERY, null, voucher.getVoucherCode())
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("VOUCHER_INVALID"));
    }

    @Test
    void orderDetail_noVoucher_voucherNull() throws Exception {
        Product product = catalog.product(catalog.category("Voucher detail none"), "Plain beans", "2.00", 10, 0);
        User customer = orders.customer();
        Order order = orders.order(customer, orders.cityAddress(customer), PaymentMethod.CASH_ON_DELIVERY,
                OrderStatus.CONFIRMED, Map.of(product, 1));

        mockMvc.perform(get("/api/orders/{id}", order.getPublicId()).with(TestAuth.as(customer)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.voucher").doesNotExist());
    }

    @Test
    void checkout_freeProductVoucher_oneUnitFree() throws Exception {
        Category category = catalog.category("Voucher free product");
        Product coffee = catalog.product(category, "Free coffee", "4.50", 10, 0);
        Product milk = catalog.product(category, "Paid milk", "2.00", 10, 0);
        User customer = orders.customer();
        Address address = orders.cityAddress(customer);
        RewardRedemption voucher = loyalty.voucher(customer, loyalty.freeProductReward(100, coffee));
        Map<Product, Integer> lines = new LinkedHashMap<>();
        lines.put(coffee, 2);
        lines.put(milk, 1);
        orders.cart(customer, lines);

        JsonNode placed = body(checkout(customer, address, PaymentMethod.CASH_ON_DELIVERY, null,
                voucher.getVoucherCode()).andExpect(status().isCreated()));

        assertThat(placed.get("subtotal").decimalValue()).isEqualByComparingTo("11.00");
        assertThat(placed.get("rewardDiscount").decimalValue()).isEqualByComparingTo("4.50");
        assertThat(catalog.quantityOf(coffee)).isEqualTo(8);
        assertThat(loyalty.reload(voucher).getStatus()).isEqualTo(RedemptionStatus.USED);
    }

    @Test
    void checkout_voucherUsedMeanwhile_409RolledBack() throws Exception {
        Product product = catalog.product(catalog.category("Voucher race"), "Race beans", "10.00", 10, 0);
        User customer = orders.customer();
        Address address = orders.cityAddress(customer);
        RewardRedemption voucher = loyalty.voucher(customer, loyalty.discountReward(100, "1.00", null));
        User other = orders.customer();
        Order otherOrder = orders.order(other, orders.cityAddress(other), PaymentMethod.CASH_ON_DELIVERY,
                OrderStatus.CONFIRMED, Map.of(product, 1));
        int stockBefore = catalog.quantityOf(product);
        orders.cart(customer, Map.of(product, 1));

        // Another transaction uses the voucher and holds the row lock: checkout still sees it AVAILABLE, then waits
        // on the lock in markUsed, and finds it USED once the other transaction commits.
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch commit = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Integer> holder = pool.submit(() -> new TransactionTemplate(transactionManager).execute(tx -> {
                int rows = redemptionRepository.markUsed(voucher.getId(), otherOrder.getId(), clock.instant());
                locked.countDown();
                try {
                    commit.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return rows;
            }));
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
            Future<MvcResult> placed = pool.submit(() -> checkout(customer, address, PaymentMethod.CASH_ON_DELIVERY,
                    null, voucher.getVoucherCode()).andReturn());
            awaitLockWait();
            commit.countDown();

            assertThat(holder.get(10, TimeUnit.SECONDS)).isEqualTo(1);
            MvcResult result = placed.get(10, TimeUnit.SECONDS);
            assertThat(result.getResponse().getStatus()).isEqualTo(409);
            assertThat(objectMapper.readTree(result.getResponse().getContentAsString()).get("code").asText())
                    .isEqualTo("VOUCHER_USED");
        } finally {
            commit.countDown();
            pool.shutdownNow();
        }

        assertThat(orderCount(customer)).isZero();
        assertThat(catalog.quantityOf(product)).isEqualTo(stockBefore);
        assertThat(cartLines(customer)).isEqualTo(1);
        assertThat(loyalty.reload(voucher).getUsedOrderId()).isEqualTo(otherOrder.getId());
    }

    // ---- giving it back -----------------------------------------------------------------------------

    @Test
    void cancel_voucherAvailableAgain() throws Exception {
        Product product = catalog.product(catalog.category("Voucher cancel"), "Cancel beans", "10.00", 10, 0);
        User customer = orders.customer();
        Address address = orders.cityAddress(customer);
        RewardRedemption voucher = loyalty.voucher(customer, loyalty.discountReward(100, "2.00", null));
        orders.cart(customer, Map.of(product, 1));
        Order order = order(body(checkout(customer, address, PaymentMethod.CASH_ON_DELIVERY, null,
                voucher.getVoucherCode()).andExpect(status().isCreated())));

        mockMvc.perform(post("/api/orders/{id}/cancel", order.getPublicId()).with(TestAuth.as(customer))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.voucher.code").value(voucher.getVoucherCode()))
                .andExpect(jsonPath("$.voucher.released").value(true));

        RewardRedemption after = loyalty.reload(voucher);
        assertThat(after.getStatus()).isEqualTo(RedemptionStatus.AVAILABLE);
        assertThat(after.getUsedOrderId()).isNull();
        orders.cart(customer, Map.of(product, 1));
        assertThat(quoteVoucher(customer, address, voucher).get("applied").asBoolean()).isTrue();
    }

    @Test
    void expiry_voucherPastDate_expired() {
        Product product = catalog.product(catalog.category("Voucher expiry"), "Expiry beans", "10.00", 10, 0);
        User customer = orders.customer();
        Address address = orders.cityAddress(customer);
        RewardRedemption voucher = loyalty.voucher(customer, loyalty.discountReward(100, "2.00", null),
                clock.instant().plus(Duration.ofMinutes(10)));
        orders.cart(customer, Map.of(product, 1));
        Order order;
        try {
            order = order(body(checkout(customer, address, PaymentMethod.KHQR, null, voucher.getVoucherCode())
                    .andExpect(status().isCreated())));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }

        clock.advance(Duration.ofMinutes(16));
        expiryJob.expireUnpaidOrders();
        expiryJob.expireUnpaidOrders(); // again: given back only once

        assertThat(orderRepository.findById(order.getId()).orElseThrow().getStatus())
                .isEqualTo(OrderStatus.CANCELLED);
        RewardRedemption after = loyalty.reload(voucher);
        assertThat(after.getStatus()).isEqualTo(RedemptionStatus.EXPIRED);
        assertThat(after.getUsedOrderId()).isNull();
    }

    @Test
    void refund_voucherAvailableAgainOnce() {
        Product product = catalog.product(catalog.category("Voucher refund"), "Refund beans", "10.00", 10, 0);
        User customer = orders.customer();
        Order order = orders.order(customer, orders.cityAddress(customer), PaymentMethod.CASH_ON_DELIVERY,
                OrderStatus.DELIVERED, Map.of(product, 1));
        RewardRedemption voucher = loyalty.voucher(customer, loyalty.discountReward(100, "2.00", null));
        loyalty.markUsed(voucher, order);

        new TransactionTemplate(transactionManager).executeWithoutResult(tx ->
                workflow.move(workflow.lock(order.getPublicId()), OrderStatus.REFUNDED, null, "test refund"));

        RewardRedemption after = loyalty.reload(voucher);
        assertThat(after.getStatus()).isEqualTo(RedemptionStatus.AVAILABLE);
        assertThat(after.getUsedOrderId()).isNull();
        // given back once: a later use on another order is not undone by this order
        Order next = orders.order(customer, orders.cityAddress(customer), PaymentMethod.CASH_ON_DELIVERY,
                OrderStatus.CONFIRMED, Map.of(product, 1));
        loyalty.markUsed(voucher, next);
        Integer givenBack = new TransactionTemplate(transactionManager).execute(tx ->
                redemptionRepository.giveBack(order.getId(), clock.instant()));
        assertThat(givenBack).isZero();
        assertThat(loyalty.reload(voucher).getUsedOrderId()).isEqualTo(next.getId());
    }

    // ---- quote = checkout ---------------------------------------------------------------------------

    @Test
    void quote_matchesCheckoutTotal_withVoucherCouponAndPromotions() throws Exception {
        Category category = catalog.category("Voucher quote equals checkout");
        Product coffee = catalog.product(category, "Voucher match coffee", "7.35", 10, 0);
        Product noodles = catalog.product(category, "Voucher match noodles", "1.20", 10, 0);
        promotions.percentageOnProducts("15", coffee);
        promotions.buyXGetY(2, 1, noodles);
        String code = promotions.uniqueCode("VMATCH");
        promotions.coupon(code, "2.00", "10.00", null, null);
        User customer = orders.customer();
        Address address = orders.cityAddress(customer);
        RewardRedemption voucher = loyalty.voucher(customer, loyalty.discountReward(100, "5.00", null));
        Map<Product, Integer> lines = new LinkedHashMap<>();
        lines.put(coffee, 3);
        lines.put(noodles, 3);
        orders.cart(customer, lines);

        JsonNode quote = body(quote(customer, address, code, voucher.getVoucherCode()).andExpect(status().isOk()));
        assertThat(quote.get("coupon").get("applied").asBoolean()).isTrue();
        assertThat(quote.get("voucher").get("applied").asBoolean()).isTrue();

        JsonNode placed = body(checkout(customer, address, PaymentMethod.CASH_ON_DELIVERY, code,
                voucher.getVoucherCode()).andExpect(status().isCreated()));

        for (String field : List.of("subtotal", "productDiscount", "orderDiscount", "rewardDiscount",
                "deliveryFee")) {
            assertThat(placed.get(field).decimalValue()).as(field)
                    .isEqualByComparingTo(quote.get(field).decimalValue());
        }
        assertThat(placed.get("totalAmount").decimalValue()).isEqualByComparingTo(quote.get("total").decimalValue());
        // 22.05 + 3.60 = 25.65; items 3.31 + 1.20 = 4.51; coupon 2.00; voucher 5.00 → 14.14 + fee
        assertThat(placed.get("subtotal").decimalValue()).isEqualByComparingTo("25.65");
        assertThat(placed.get("productDiscount").decimalValue()).isEqualByComparingTo("4.51");
        assertThat(placed.get("orderDiscount").decimalValue()).isEqualByComparingTo("2.00");
        assertThat(placed.get("rewardDiscount").decimalValue()).isEqualByComparingTo("5.00");
        assertThat(placed.get("totalAmount").decimalValue())
                .isEqualByComparingTo(new BigDecimal("14.14").add(placed.get("deliveryFee").decimalValue()));
    }

    // ---- helpers -----------------------------------------------------------------------------------

    /** Waits until some database session is blocked on a lock (the checkout waiting in markUsed). */
    private void awaitLockWait() throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            Long waiting = jdbc.queryForObject("select count(*) from pg_stat_activity where wait_event_type = 'Lock'",
                    Long.class);
            if (waiting != null && waiting > 0) {
                return;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("checkout never waited on the voucher row lock");
    }

    private ResultActions quote(User customer, Address address, String couponCode, String voucherCode)
            throws Exception {
        var request = get("/api/checkout/quote").with(TestAuth.as(customer))
                .param("addressPublicId", address.getPublicId().toString())
                .param("paymentMethod", "CASH_ON_DELIVERY");
        if (couponCode != null) {
            request.param("couponCode", couponCode);
        }
        if (voucherCode != null) {
            request.param("voucherCode", voucherCode);
        }
        return mockMvc.perform(request);
    }

    private JsonNode quoteVoucher(User customer, Address address, RewardRedemption voucher) throws Exception {
        return body(quote(customer, address, null, voucher.getVoucherCode()).andExpect(status().isOk()))
                .get("voucher");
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

    private long cartLines(User customer) {
        return jdbc.queryForObject("select count(*) from cart_items ci join carts c on c.id = ci.cart_id "
                + "where c.user_id = ?", Long.class, customer.getId());
    }
}
