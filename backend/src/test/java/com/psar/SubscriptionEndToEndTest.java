package com.psar;

import com.fasterxml.jackson.databind.JsonNode;
import com.psar.catalog.entity.Product;
import com.psar.payment.entity.Payment;
import com.psar.payment.entity.PaymentEventSource;
import com.psar.payment.entity.PaymentOutcome;
import com.psar.payment.gateway.GatewayPayment;
import com.psar.payment.job.PaymentCheckJob;
import com.psar.payment.repository.PaymentRepository;
import com.psar.payment.service.bakong.FakeBakongClient;
import com.psar.payment.service.confirm.PaymentConfirmation;
import com.psar.payment.service.confirm.PaymentProcessor;
import com.psar.subscription.job.SubscriptionExpiryJob;
import com.psar.subscription.job.UnpaidSubscriptionExpiryJob;
import com.psar.support.CatalogFixtures;
import com.psar.support.IntegrationTest;
import com.psar.support.OrderFixtures;
import com.psar.support.SubscriptionFixtures;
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
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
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
 * Phase 8 end to end, with real JWTs and the API (task8.md "Merge order" step 4). CITY at the shop, fee $1.00,
 * rice $12.00, the seeded point rules (> $50 → 1, members 2). Payments are made at the fake Bakong and found by
 * the payment check job, as in production.
 * <ol>
 *   <li>the admin raises Monthly to $5.99 (a manager may not); the customer buys Monthly → KHQR $5.99 → paid →
 *       member, notified;</li>
 *   <li>a members-only $3-off order promotion: the member's $60.00 CITY quote is 60 − 3 + 0 (free member
 *       delivery, saving $1.00) = <b>$57.00</b>, a non-member's 60 + 1 = $61.00; delivered → 57 > 50 →
 *       <b>2 member points</b>;</li>
 *   <li>Yearly bought early → starts when Monthly ends (13 months in all);</li>
 *   <li>a second purchase while one is unpaid → 409; the unpaid one expires after 15 min, its late payment
 *       still activates it (stacked after Yearly); the admin cancels that latest period → refund flagged,
 *       membership back to the Yearly end; cancelling Yearly (not the latest) → 409;</li>
 *   <li>2 days before the end the job sends one reminder (once); after the end it expires the periods: the next
 *       $60.00 order pays the $1.00 fee and earns <b>1 point</b>.</li>
 * </ol>
 */
class SubscriptionEndToEndTest extends IntegrationTest {

    private static final String PASSWORD = "Password123!";
    private static final String MONTHLY = SubscriptionFixtures.MONTHLY.toString();
    private static final String YEARLY = SubscriptionFixtures.YEARLY.toString();

    @Autowired
    private CatalogFixtures fixtures;

    @Autowired
    private OrderFixtures orders;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private FakeBakongClient fakeBakong;

    @Autowired
    private PaymentCheckJob paymentCheckJob;

    @Autowired
    private PaymentProcessor paymentProcessor;

    @Autowired
    private UnpaidSubscriptionExpiryJob unpaidExpiryJob;

    @Autowired
    private SubscriptionExpiryJob expiryJob;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private UserProfileRepository userProfileRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Test
    void subscription_buyPayBenefitsRenewLateCancelRemindAndExpire() throws Exception {
        Product rice = fixtures.product(fixtures.category("E2E subscription " + shortId()), "Fragrant rice", "12.00",
                100, 0);
        String admin = loginAs(Role.ADMIN);
        String manager = loginAs(Role.MANAGER);
        String staff = loginAs(Role.STAFF);
        String customer = registerCustomer();
        String customerId = body(send(get("/api/me"), customer, null).andExpect(status().isOk()))
                .get("publicId").asText();
        String address = addCityAddress(customer);
        String other = registerCustomer();
        String otherAddress = addCityAddress(other);

        // ---- 1. the admin edits Monthly; the customer buys it and pays: a member, notified -----------------------
        Map<String, Object> monthly = Map.of("name", "Monthly", "durationMonths", 1, "price", "5.99");
        send(put("/api/admin/subscription-plans/" + MONTHLY), manager, monthly).andExpect(status().isForbidden());
        send(put("/api/admin/subscription-plans/" + MONTHLY), admin, monthly).andExpect(status().isOk());
        JsonNode plans = body(send(get("/api/public/subscription-plans"), null, null).andExpect(status().isOk()));
        assertThat(plans.findValuesAsText("publicId")).contains(MONTHLY, YEARLY);

        JsonNode bought = body(buy(customer, MONTHLY).andExpect(status().isCreated()));
        assertThat(bought.get("status").asText()).isEqualTo("PENDING");
        assertMoney(bought.get("payment"), "amount", "5.99");
        assertThat(bought.at("/payment/qrString").asText()).isNotBlank();
        String monthlyId = bought.get("publicId").asText();
        payByCheckJob(bought);

        JsonNode me = me(customer);
        assertThat(me.get("member").asBoolean()).isTrue();
        assertThat(me.get("planName").asText()).isEqualTo("Monthly");
        JsonNode monthlyPeriod = subscription(customer, monthlyId);
        assertThat(monthlyPeriod.get("status").asText()).isEqualTo("ACTIVE");
        assertThat(notificationCount(customer, "SUBSCRIPTION_ACTIVATED")).isOne();

        // ---- 2. member benefits: free city delivery, a members-only promotion, member points -----------------------
        createMembersOnlyDiscount(manager, "3.00");
        JsonNode promotions = body(send(get("/api/public/promotions"), null, null).andExpect(status().isOk()));
        assertThat(promotions.toString()).contains("\"membersOnly\":true");

        addToCart(customer, rice, 5);
        JsonNode quote = quote(customer, address);
        assertMoney(quote, "subtotal", "60.00");
        assertMoney(quote, "orderDiscount", "3.00");
        assertMoney(quote, "deliveryFee", "0.00");
        assertMoney(quote, "total", "57.00");
        assertThat(quote.at("/member/member").asBoolean()).isTrue();
        assertThat(quote.at("/member/freeDelivery").asBoolean()).isTrue();
        assertMoney(quote.get("member"), "saving", "1.00");

        addToCart(other, rice, 5);
        JsonNode otherQuote = quote(other, otherAddress);
        assertMoney(otherQuote, "orderDiscount", "0.00");
        assertMoney(otherQuote, "deliveryFee", "1.00");
        assertMoney(otherQuote, "total", "61.00");
        assertThat(otherQuote.at("/member/member").asBoolean()).isFalse();

        JsonNode memberOrder = body(checkout(customer, address).andExpect(status().isCreated()));
        assertMoney(memberOrder, "totalAmount", "57.00");
        String memberOrderId = memberOrder.get("publicId").asText();
        fulfil(staff, memberOrderId);
        JsonNode detail = body(send(get("/api/orders/" + memberOrderId), customer, null).andExpect(status().isOk()));
        assertThat(detail.get("memberOrder").asBoolean()).isTrue();
        assertThat(detail.get("freeMemberDelivery").asBoolean()).isTrue();
        assertThat(balance(customer)).isEqualTo(2);

        // ---- 3. Yearly bought early: it starts when Monthly ends -------------------------------------------------
        JsonNode yearly = body(buy(customer, YEARLY).andExpect(status().isCreated()));
        payByCheckJob(yearly);
        String yearlyId = yearly.get("publicId").asText();
        Instant monthlyEnd = instant(monthlyPeriod, "endDate");
        JsonNode yearlyPeriod = subscription(customer, yearlyId);
        assertThat(yearlyPeriod.get("status").asText()).isEqualTo("ACTIVE");
        assertThat(instant(yearlyPeriod, "startDate")).isEqualTo(monthlyEnd);
        Instant yearlyEnd = instant(yearlyPeriod, "endDate");
        assertThat(yearlyEnd).isEqualTo(monthlyEnd.atOffset(ZoneOffset.UTC).plusMonths(12).toInstant());
        assertThat(instant(me(customer), "memberUntil")).isEqualTo(yearlyEnd);

        // ---- 4. one unpaid purchase at a time; a late payment still counts; the admin cancels the latest --------
        JsonNode unpaid = body(buy(customer, MONTHLY).andExpect(status().isCreated()));
        buy(customer, MONTHLY).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SUBSCRIPTION_PENDING"));
        assertThat(me(customer).at("/pending/publicId").asText()).isEqualTo(unpaid.get("publicId").asText());
        clock.advance(Duration.ofMinutes(16));
        unpaidExpiryJob.expireUnpaid();
        String lateId = unpaid.get("publicId").asText();
        assertThat(subscription(customer, lateId).get("status").asText()).isEqualTo("CANCELLED");

        assertThat(payLate(unpaid)).isEqualTo(PaymentOutcome.APPLIED);
        JsonNode latePeriod = subscription(customer, lateId);
        assertThat(latePeriod.get("status").asText()).isEqualTo("ACTIVE");
        assertThat(instant(latePeriod, "startDate")).isEqualTo(yearlyEnd);
        assertThat(instant(me(customer), "memberUntil")).isEqualTo(instant(latePeriod, "endDate"));

        send(post("/api/admin/subscriptions/" + yearlyId + "/cancel"), admin, Map.of("reason", "Wrong one"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SUBSCRIPTION_NOT_CANCELLABLE"));
        send(post("/api/admin/subscriptions/" + lateId + "/cancel"), manager, Map.of("reason", "Refund"))
                .andExpect(status().isForbidden());
        JsonNode cancelled = body(send(post("/api/admin/subscriptions/" + lateId + "/cancel"), admin,
                Map.of("reason", "Paid twice by mistake")).andExpect(status().isOk()));
        assertThat(cancelled.get("status").asText()).isEqualTo("CANCELLED");
        assertThat(cancelled.at("/payment/refundRequired").asBoolean()).isTrue();
        assertThat(instant(me(customer), "memberUntil")).isEqualTo(yearlyEnd);
        JsonNode adminView = body(send(get("/api/admin/users/" + customerId + "/subscription"), manager, null)
                .andExpect(status().isOk()));
        assertThat(adminView.at("/membership/member").asBoolean()).isTrue();
        assertThat(adminView.at("/periods/content").size()).isEqualTo(3); // Monthly, Yearly, the late one

        // ---- 5. a reminder 2 days before the end (once); after the end everything has expired ----------------
        clock.advance(Duration.between(clock.instant(), yearlyEnd.minus(Duration.ofDays(2))));
        expiryJob.expireAndRemind();
        expiryJob.expireAndRemind();
        assertThat(notificationCount(customer, "SUBSCRIPTION_EXPIRING")).isOne();
        assertThat(subscription(customer, monthlyId).get("status").asText()).isEqualTo("EXPIRED");
        assertThat(me(customer).get("member").asBoolean()).isTrue();

        clock.advance(Duration.ofDays(3));
        expiryJob.expireAndRemind();
        assertThat(subscription(customer, yearlyId).get("status").asText()).isEqualTo("EXPIRED");
        assertThat(me(customer).get("member").asBoolean()).isFalse();

        addToCart(customer, rice, 5);
        JsonNode after = body(checkout(customer, address).andExpect(status().isCreated()));
        assertMoney(after, "deliveryFee", "1.00");
        assertMoney(after, "totalAmount", "61.00");
        fulfil(staff, after.get("publicId").asText());
        assertThat(balance(customer)).isEqualTo(3);
    }

    // ---- helpers ---------------------------------------------------------------------------------------

    private ResultActions buy(String token, String planId) throws Exception {
        return send(post("/api/subscriptions"), token, Map.of("planId", planId));
    }

    /** The customer scans the QR (fake Bakong); the check job finds the payment a couple of minutes later. */
    private void payByCheckJob(JsonNode purchase) {
        Payment payment = payment(purchase);
        fakeBakong.markPaid(payment.getProviderRef(), payment.getAmount(), payment.getCurrency());
        clock.advance(Duration.ofMinutes(2));
        assertThat(paymentCheckJob.checkPayments()).isPositive();
    }

    /** Money arrives for a purchase already cancelled as unpaid (the check job no longer asks about it). */
    private PaymentOutcome payLate(JsonNode purchase) {
        Payment payment = payment(purchase);
        fakeBakong.markPaid(payment.getProviderRef(), payment.getAmount(), payment.getCurrency());
        GatewayPayment paid = fakeBakong.findPaid(payment.getProviderRef()).orElseThrow();
        return paymentProcessor.confirm(new PaymentConfirmation(PaymentEventSource.WEBHOOK, payment.getProvider(),
                payment.getProviderRef(), paid.transactionRef(), paid.amount(), paid.currency(), clock.instant(),
                paid.raw(), true));
    }

    private Payment payment(JsonNode purchase) {
        return paymentRepository.findByPublicId(UUID.fromString(purchase.at("/payment/publicId").asText()))
                .orElseThrow();
    }

    private JsonNode me(String token) throws Exception {
        return body(send(get("/api/subscriptions/me"), token, null).andExpect(status().isOk()));
    }

    private JsonNode subscription(String token, String publicId) throws Exception {
        return body(send(get("/api/subscriptions/" + publicId), token, null).andExpect(status().isOk()));
    }

    private static Instant instant(JsonNode node, String field) {
        return Instant.parse(node.get(field).asText());
    }

    /** Staff take a COD order from CONFIRMED to DELIVERED (CITY: driver first). */
    private void fulfil(String staff, String orderId) throws Exception {
        String url = "/api/admin/orders/" + orderId;
        send(patch(url + "/status"), staff, Map.of("status", "PROCESSING")).andExpect(status().isOk());
        send(put(url + "/driver"), staff, Map.of("driverPublicId", orders.driver().getPublicId()))
                .andExpect(status().isOk());
        send(patch(url + "/status"), staff, Map.of("status", "OUT_FOR_DELIVERY")).andExpect(status().isOk());
        send(patch(url + "/status"), staff, Map.of("status", "DELIVERED")).andExpect(status().isOk());
    }

    private void createMembersOnlyDiscount(String manager, String amount) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", "Members $" + amount + " off " + shortId());
        body.put("type", "FIXED_AMOUNT");
        body.put("applyTo", "ORDER");
        body.put("discountValue", amount);
        body.put("membersOnly", true);
        body.put("startDate", clock.instant().minus(Duration.ofHours(1)).toString());
        body.put("endDate", clock.instant().plus(Duration.ofDays(30)).toString());
        send(post("/api/admin/promotions"), manager, body).andExpect(status().isCreated());
    }

    private int balance(String token) throws Exception {
        return body(send(get("/api/points"), token, null).andExpect(status().isOk())).get("balance").asInt();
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

    private JsonNode quote(String token, String address) throws Exception {
        return body(send(get("/api/checkout/quote").param("addressPublicId", address)
                .param("paymentMethod", "CASH_ON_DELIVERY"), token, null).andExpect(status().isOk()));
    }

    private ResultActions checkout(String token, String address) throws Exception {
        return send(post("/api/checkout"), token, Map.of("addressPublicId", address,
                "paymentMethod", "CASH_ON_DELIVERY"));
    }

    private static void assertMoney(JsonNode node, String field, String expected) {
        assertThat(node.get(field)).as(field).isNotNull();
        assertThat(node.get(field).decimalValue()).as(field).isEqualByComparingTo(new BigDecimal(expected));
    }

    private String registerCustomer() throws Exception {
        String email = "e2e-member-" + shortId() + "@test.local";
        send(post("/api/auth/register"), null, Map.of("email", email, "password", PASSWORD, "fullName", "Sok Dara"))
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
        address.put("receiverName", "Sok Dara");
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
