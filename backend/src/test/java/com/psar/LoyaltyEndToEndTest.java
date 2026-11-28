package com.psar;

import com.fasterxml.jackson.databind.JsonNode;
import com.psar.catalog.entity.Product;
import com.psar.loyalty.job.PointsExpiryJob;
import com.psar.support.CatalogFixtures;
import com.psar.support.IntegrationTest;
import com.psar.support.OrderFixtures;
import com.psar.user.entity.Role;
import com.psar.user.entity.User;
import com.psar.user.entity.UserProfile;
import com.psar.user.repository.UserProfileRepository;
import com.psar.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Phase 7 end to end, with real JWTs and only the API (task7.md "Merge order" step 4). CITY at the shop, fee $1.00,
 * rice $12.00, the seeded point rules (> $50 → 1, > $100 → 5):
 * <ol>
 *   <li>order 1, COD, 10 rice = $120.00 + $1.00 → delivered: 120.00 > 100 → <b>5 points</b>, notified;</li>
 *   <li>the admin adds 200 (205); the customer redeems the $5 voucher for 100 (105);</li>
 *   <li>order 2, KHQR, 3 rice = $36.00, coupon $2 (from $10) + the voucher: 36.00 − 2.00 − 5.00 + 1.00 =
 *       <b>$30.00</b> in the quote and at checkout; the voucher is USED → the order is cancelled → AVAILABLE;</li>
 *   <li>order 3, COD, 10 rice with the voucher: 120.00 − 5.00 + 1.00 = <b>$116.00</b> → delivered: 115.00 > 100 →
 *       5 points (110) → refunded: points reversed (105), the voucher AVAILABLE again;</li>
 *   <li>a free-delivery voucher (50 → 55) on an order that already has free delivery: the quote explains,
 *       checkout 422, the voucher is kept;</li>
 *   <li>a year and a bit later the expiry job expires every point: balance 0.</li>
 * </ol>
 */
class LoyaltyEndToEndTest extends IntegrationTest {

    private static final String PASSWORD = "Password123!";

    @Autowired
    private CatalogFixtures fixtures;

    @Autowired
    private OrderFixtures orders;

    @Autowired
    private PointsExpiryJob pointsExpiryJob;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private UserProfileRepository userProfileRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Test
    void loyalty_earnRedeemVoucherCancelRefundFreeDeliveryAndExpiry() throws Exception {
        Product rice = fixtures.product(fixtures.category("E2E loyalty " + shortId()), "Fragrant rice", "12.00", 100,
                0);
        String admin = loginAs(Role.ADMIN);
        String manager = loginAs(Role.MANAGER);
        String staff = loginAs(Role.STAFF);
        String customer = registerCustomer();
        String customerId = body(send(get("/api/me"), customer, null).andExpect(status().isOk()))
                .get("publicId").asText();
        String address = addCityAddress(customer);

        // ---- the admin sets up two rewards (a manager may not) -------------------------------------------------
        Map<String, Object> fiveOff = Map.of("name", "$5 off " + shortId(), "pointsCost", 100,
                "rewardType", "DISCOUNT_VOUCHER", "discountAmount", "5.00");
        send(post("/api/admin/rewards"), manager, fiveOff).andExpect(status().isForbidden());
        String fiveOffId = body(send(post("/api/admin/rewards"), admin, fiveOff).andExpect(status().isCreated()))
                .get("publicId").asText();
        String freeDeliveryId = body(send(post("/api/admin/rewards"), admin, Map.of("name", "Free delivery "
                + shortId(), "pointsCost", 50, "rewardType", "FREE_DELIVERY")).andExpect(status().isCreated()))
                .get("publicId").asText();

        // ---- 1. a $120 order is delivered: 5 points, notified -------------------------------------------------
        addToCart(customer, rice, 10);
        JsonNode first = body(checkout(customer, address, "CASH_ON_DELIVERY", null, null)
                .andExpect(status().isCreated()));
        assertMoney(first, "totalAmount", "121.00");
        fulfil(staff, first.get("publicId").asText());
        assertThat(balance(customer)).isEqualTo(5);
        assertThat(notificationCount(customer, "POINTS_EARNED")).isOne();

        // ---- 2. the admin adds 200; the customer redeems the $5 voucher ---------------------------------------
        send(post("/api/admin/users/" + customerId + "/points"), admin, Map.of("delta", 200, "note", "Welcome"))
                .andExpect(status().is2xxSuccessful());
        assertThat(balance(customer)).isEqualTo(205);
        JsonNode redeemed = body(send(post("/api/rewards/" + fiveOffId + "/redeem"), customer, null)
                .andExpect(status().is2xxSuccessful()));
        assertThat(redeemed.get("pointsBalance").asInt()).isEqualTo(105);
        String voucher = redeemed.at("/voucher/code").asText();
        assertThat(voucher).startsWith("PSAR-");

        // ---- 3. voucher + coupon: the quote and checkout agree; cancelling gives the voucher back -------------
        String coupon = ("SAVE2" + shortId()).toUpperCase();
        createCoupon(manager, coupon, "2.00", "10.00");
        addToCart(customer, rice, 3);
        JsonNode quote = quote(customer, address, "KHQR", coupon, voucher.toLowerCase());
        assertMoney(quote, "subtotal", "36.00");
        assertMoney(quote, "orderDiscount", "2.00");
        assertMoney(quote, "rewardDiscount", "5.00");
        assertMoney(quote, "deliveryFee", "1.00");
        assertMoney(quote, "total", "30.00");
        assertThat(quote.at("/voucher/applied").asBoolean()).isTrue();
        assertThat(quote.at("/coupon/applied").asBoolean()).isTrue();

        JsonNode second = body(checkout(customer, address, "KHQR", coupon, voucher).andExpect(status().isCreated()));
        String secondId = second.get("publicId").asText();
        assertMoney(second, "rewardDiscount", "5.00");
        assertMoney(second, "totalAmount", "30.00");
        assertThat(voucherStatus(customer, voucher)).isEqualTo("USED");
        JsonNode secondDetail = body(send(get("/api/orders/" + secondId), customer, null).andExpect(status().isOk()));
        assertThat(secondDetail.at("/voucher/code").asText()).isEqualTo(voucher);
        assertMoney(secondDetail.get("voucher"), "discountAmount", "5.00");

        send(post("/api/orders/" + secondId + "/cancel"), customer, Map.of("reason", "Wrong address"))
                .andExpect(status().isOk());
        assertThat(voucherStatus(customer, voucher)).isEqualTo("AVAILABLE");

        // ---- 4. the voucher on a delivered order, then a refund: points reversed, voucher back ----------------
        addToCart(customer, rice, 10);
        JsonNode third = body(checkout(customer, address, "CASH_ON_DELIVERY", null, voucher)
                .andExpect(status().isCreated()));
        String thirdId = third.get("publicId").asText();
        assertMoney(third, "totalAmount", "116.00");
        fulfil(staff, thirdId);
        assertThat(balance(customer)).isEqualTo(110);

        send(post("/api/admin/orders/" + thirdId + "/refund"), admin, Map.of("reason", "Damaged", "restock", true))
                .andExpect(status().isOk());
        assertThat(balance(customer)).isEqualTo(105);
        assertThat(voucherStatus(customer, voucher)).isEqualTo("AVAILABLE");
        assertThat(transactionTypes(customer)).contains("REFUND");

        // ---- 5. a free-delivery voucher on an order that is already free: refused, kept ------------------------
        createFreeDelivery(manager);
        JsonNode freeVoucher = body(send(post("/api/rewards/" + freeDeliveryId + "/redeem"), customer, null)
                .andExpect(status().is2xxSuccessful()));
        assertThat(freeVoucher.get("pointsBalance").asInt()).isEqualTo(55);
        String freeCode = freeVoucher.at("/voucher/code").asText();
        addToCart(customer, rice, 1);
        JsonNode free = quote(customer, address, "KHQR", null, freeCode);
        assertMoney(free, "deliveryFee", "0.00");
        assertThat(free.at("/voucher/applied").asBoolean()).isFalse();
        assertThat(free.at("/voucher/reason").asText()).isNotBlank();
        checkout(customer, address, "KHQR", null, freeCode).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("VOUCHER_INVALID"));
        assertThat(voucherStatus(customer, freeCode)).isEqualTo("AVAILABLE");
        assertThat(balance(customer)).isEqualTo(55);

        // ---- 6. a year and a bit later every point has expired ------------------------------------------------
        clock.advance(Duration.ofDays(367));
        pointsExpiryJob.expirePoints();
        assertThat(balance(customer)).isZero();
        assertThat(transactionTypes(customer)).contains("EXPIRE");
    }

    // ---- helpers ---------------------------------------------------------------------------------------

    /** Staff take a COD order from CONFIRMED to DELIVERED (CITY: driver first). */
    private void fulfil(String staff, String orderId) throws Exception {
        String url = "/api/admin/orders/" + orderId;
        send(patch(url + "/status"), staff, Map.of("status", "PROCESSING")).andExpect(status().isOk());
        send(put(url + "/driver"), staff, Map.of("driverPublicId", orders.driver().getPublicId()))
                .andExpect(status().isOk());
        send(patch(url + "/status"), staff, Map.of("status", "OUT_FOR_DELIVERY")).andExpect(status().isOk());
        send(patch(url + "/status"), staff, Map.of("status", "DELIVERED")).andExpect(status().isOk());
    }

    private void createCoupon(String manager, String code, String amount, String minOrder) throws Exception {
        Map<String, Object> body = promotionBody("Coupon " + code, "FIXED_AMOUNT");
        body.put("discountValue", amount);
        body.put("minOrderAmount", minOrder);
        body.put("couponCode", code);
        send(post("/api/admin/promotions"), manager, body).andExpect(status().isCreated());
    }

    private void createFreeDelivery(String manager) throws Exception {
        send(post("/api/admin/promotions"), manager, promotionBody("Free delivery week " + shortId(),
                "FREE_DELIVERY")).andExpect(status().isCreated());
    }

    private Map<String, Object> promotionBody(String name, String type) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("type", type);
        body.put("applyTo", "ORDER");
        body.put("startDate", clock.instant().minus(Duration.ofHours(1)).toString());
        body.put("endDate", clock.instant().plus(Duration.ofDays(30)).toString());
        return body;
    }

    private int balance(String token) throws Exception {
        return body(send(get("/api/points"), token, null).andExpect(status().isOk())).get("balance").asInt();
    }

    private List<String> transactionTypes(String token) throws Exception {
        JsonNode page = body(send(get("/api/points/transactions").param("size", "100"), token, null)
                .andExpect(status().isOk()));
        List<String> types = new ArrayList<>();
        page.get("content").forEach(t -> types.add(t.get("type").asText()));
        return types;
    }

    private String voucherStatus(String token, String code) throws Exception {
        JsonNode page = body(send(get("/api/vouchers").param("size", "100"), token, null)
                .andExpect(status().isOk()));
        for (JsonNode voucher : page.get("content")) {
            if (voucher.get("code").asText().equals(code)) {
                return voucher.get("status").asText();
            }
        }
        throw new AssertionError("no voucher " + code + " in " + page);
    }

    private int notificationCount(String token, String type) throws Exception {
        JsonNode page = body(send(get("/api/notifications").param("size", "100"), token, null)
                .andExpect(status().isOk()));
        int count = 0;
        for (JsonNode n : page.get("content")) {
            if (n.get("type").asText().equals(type)) {
                count++;
            }
        }
        return count;
    }

    private void addToCart(String token, Product product, int quantity) throws Exception {
        send(post("/api/cart/items"), token, Map.of("productPublicId", product.getPublicId(), "quantity", quantity))
                .andExpect(status().isOk());
    }

    private JsonNode quote(String token, String address, String method, String couponCode, String voucherCode)
            throws Exception {
        MockHttpServletRequestBuilder request = get("/api/checkout/quote")
                .param("addressPublicId", address).param("paymentMethod", method);
        if (couponCode != null) {
            request.param("couponCode", couponCode);
        }
        if (voucherCode != null) {
            request.param("voucherCode", voucherCode);
        }
        return body(send(request, token, null).andExpect(status().isOk()));
    }

    private ResultActions checkout(String token, String address, String method, String couponCode,
                                   String voucherCode) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("addressPublicId", address);
        body.put("paymentMethod", method);
        if (couponCode != null) {
            body.put("couponCode", couponCode);
        }
        if (voucherCode != null) {
            body.put("voucherCode", voucherCode);
        }
        return send(post("/api/checkout"), token, body);
    }

    private static void assertMoney(JsonNode node, String field, String expected) {
        assertThat(node.get(field)).as(field).isNotNull();
        assertThat(node.get(field).decimalValue()).as(field).isEqualByComparingTo(new BigDecimal(expected));
    }

    private String registerCustomer() throws Exception {
        String email = "e2e-loyal-" + shortId() + "@test.local";
        send(post("/api/auth/register"), null, Map.of("email", email, "password", PASSWORD, "fullName", "Keo Bopha"))
                .andExpect(status().isCreated());
        return login(email);
    }

    /** Staff accounts can't self-register, so create one directly and log in through the API. */
    private String loginAs(Role role) throws Exception {
        String email = "e2e-" + role.name().toLowerCase() + "-" + shortId() + "@test.local";
        User user = new User();
        user.setEmail(email);
        user.setPasswordHash(passwordEncoder.encode(PASSWORD));
        user.setRole(role);
        user = userRepository.save(user);
        UserProfile profile = new UserProfile();
        profile.setUser(user);
        profile.setFullName("E2E " + role.name());
        userProfileRepository.save(profile);
        return login(email);
    }

    private String login(String email) throws Exception {
        return body(send(post("/api/auth/login"), null, Map.of("email", email, "password", PASSWORD))
                .andExpect(status().isOk()))
                .get("accessToken").asText();
    }

    private String addCityAddress(String token) throws Exception {
        Map<String, Object> address = new LinkedHashMap<>();
        address.put("label", "Home");
        address.put("receiverName", "Keo Bopha");
        address.put("phone", "012345678");
        address.put("deliveryType", "CITY");
        address.put("province", "Phnom Penh");
        address.put("latitude", OrderFixtures.PP_LAT.toPlainString());
        address.put("longitude", OrderFixtures.PP_LNG.toPlainString());
        address.put("street", "St. 13");
        return body(send(post("/api/addresses"), token, address).andExpect(status().isCreated()))
                .get("publicId").asText();
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String accessToken, Object body) throws Exception {
        if (accessToken != null) {
            request.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken);
        }
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json(body));
        }
        return mockMvc.perform(request);
    }

    private JsonNode body(ResultActions result) throws Exception {
        return objectMapper.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private static String shortId() {
        return UUID.randomUUID().toString().substring(0, 8);
    }
}
