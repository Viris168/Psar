package com.psar.subscription.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.psar.payment.entity.Payment;
import com.psar.payment.entity.PaymentEventSource;
import com.psar.payment.entity.PaymentOutcome;
import com.psar.payment.entity.PaymentStatus;
import com.psar.payment.entity.PaymentType;
import com.psar.payment.gateway.GatewayPayment;
import com.psar.payment.service.bakong.FakeBakongClient;
import com.psar.payment.service.confirm.PaymentConfirmation;
import com.psar.payment.service.confirm.PaymentProcessor;
import com.psar.subscription.entity.SubscriptionPlan;
import com.psar.subscription.entity.SubscriptionStatus;
import com.psar.subscription.entity.UserSubscription;
import com.psar.subscription.repository.UserSubscriptionRepository;
import com.psar.subscription.service.MembershipService;
import com.psar.support.IntegrationTest;
import com.psar.support.OrderFixtures;
import com.psar.support.SubscriptionFixtures;
import com.psar.support.SystemFixtures;
import com.psar.user.entity.Role;
import com.psar.user.entity.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Pageable;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static com.psar.support.TestAuth.as;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** /api/subscriptions: buying (PENDING + KHQR), cancelling an unpaid purchase, my membership / history / detail. */
class SubscriptionControllerTest extends IntegrationTest {

    private static final String API = "/api/subscriptions";

    @Autowired
    private OrderFixtures orders;
    @Autowired
    private SystemFixtures system;
    @Autowired
    private SubscriptionFixtures subscriptions;
    @Autowired
    private UserSubscriptionRepository subscriptionRepository;
    @Autowired
    private MembershipService membershipService;
    @Autowired
    private PaymentProcessor processor;
    @Autowired
    private FakeBakongClient fakeBakong;

    // ---- buy ---------------------------------------------------------------------------------------

    @Test
    void buy_activePlan_pendingWithKhqrPayment() throws Exception {
        User customer = orders.customer();
        Instant before = clock.instant();

        JsonNode body = read(buy(customer, SubscriptionFixtures.YEARLY)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.planName").value("Yearly"))
                .andExpect(jsonPath("$.durationMonths").value(12))
                .andExpect(jsonPath("$.pricePaid").value(49.99))
                .andExpect(jsonPath("$.freeCityDelivery").value(true))
                .andExpect(jsonPath("$.startDate").doesNotExist())
                .andExpect(jsonPath("$.id").doesNotExist())
                .andExpect(jsonPath("$.payment.status").value("PENDING"))
                .andExpect(jsonPath("$.payment.method").value("KHQR"))
                .andExpect(jsonPath("$.payment.amount").value(49.99))
                .andExpect(jsonPath("$.payment.currency").value("USD"))
                .andExpect(jsonPath("$.payment.qrString").isNotEmpty()));

        UserSubscription period = subscriptionRepository.findByPublicIdAndUserId(
                UUID.fromString(body.get("publicId").asText()), customer.getId()).orElseThrow();
        assertThat(period.getStatus()).isEqualTo(SubscriptionStatus.PENDING);
        assertThat(period.getPlanId()).isEqualTo(subscriptions.yearly().getId());
        assertThat(period.getExpiresAt()).isBetween(before.plus(Duration.ofMinutes(15)).minusMillis(1),
                clock.instant().plus(Duration.ofMinutes(15)));
        Payment payment = subscriptions.payment(period);
        assertThat(payment.getPaymentType()).isEqualTo(PaymentType.SUBSCRIPTION);
        assertThat(payment.getOrderId()).isNull();
        assertThat(payment.getAmount()).isEqualByComparingTo("49.99");
        assertThat(payment.getExpiresAt()).isEqualTo(period.getExpiresAt());
        assertThat(payment.getQrString()).contains(period.reference());
        assertThat(body.get("payment").get("publicId").asText()).isEqualTo(payment.getPublicId().toString());
        assertThat(Instant.parse(body.get("expiresAt").asText())).isEqualTo(period.getExpiresAt());
        // not a member until it is paid
        assertThat(membershipService.isMember(customer.getId(), clock.instant())).isFalse();
    }

    @Test
    void buy_inactivePlan_422() throws Exception {
        User customer = orders.customer();
        SubscriptionPlan plan = subscriptions.plan(1, "2.00");
        deactivate(plan);

        buy(customer, plan.getPublicId())
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("PLAN_INACTIVE"));
        buy(customer, UUID.randomUUID())
                .andExpect(status().isNotFound());
        mockMvc.perform(post(API).with(as(customer)).contentType(APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        assertThat(subscriptionRepository.findByUserId(customer.getId(), Pageable.unpaged())).isEmpty();
    }

    @Test
    void buy_alreadyPending_409() throws Exception {
        User customer = orders.customer();
        buy(customer, SubscriptionFixtures.MONTHLY).andExpect(status().isCreated());

        buy(customer, SubscriptionFixtures.YEARLY)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SUBSCRIPTION_PENDING"));
    }

    @Test
    void buy_twiceConcurrently_onePending409() throws Exception {
        User customer = orders.customer();
        int buyers = 5;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(buyers);
        List<MockHttpServletResponse> responses = new ArrayList<>();
        try {
            List<Future<MockHttpServletResponse>> futures = new ArrayList<>();
            for (int i = 0; i < buyers; i++) {
                futures.add(pool.submit(buyAfter(start, customer)));
            }
            start.countDown();
            for (Future<MockHttpServletResponse> future : futures) {
                responses.add(future.get());
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(responses).extracting(MockHttpServletResponse::getStatus)
                .containsOnly(201, 409)
                .filteredOn(code -> code == 201).hasSize(1);
        for (MockHttpServletResponse response : responses) {
            if (response.getStatus() == 409) {
                assertThat(objectMapper.readTree(response.getContentAsString()).get("code").asText())
                        .isEqualTo("SUBSCRIPTION_PENDING");
            }
        }
        assertThat(subscriptionRepository.findByUserId(customer.getId(), Pageable.unpaged()).getContent())
                .singleElement()
                .satisfies(s -> assertThat(s.getStatus()).isEqualTo(SubscriptionStatus.PENDING));
    }

    @Test
    void buy_whileMember_allowedAndStacked() throws Exception {
        User customer = orders.customer();
        UserSubscription current = subscriptions.member(customer);

        JsonNode body = read(buy(customer, SubscriptionFixtures.MONTHLY).andExpect(status().isCreated()));
        UserSubscription renewal = find(customer, body);
        assertThat(confirm(renewal)).isEqualTo(PaymentOutcome.APPLIED);

        assertThat(subscriptions.reload(renewal).getStartDate()).isEqualTo(current.getEndDate());
        mockMvc.perform(get(API + "/me").with(as(customer)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.member").value(true))
                .andExpect(jsonPath("$.memberUntil").value(subscriptions.reload(renewal).getEndDate().toString()))
                .andExpect(jsonPath("$.pending").doesNotExist());
    }

    @Test
    void buy_thenSimulatePay_memberNow() throws Exception {
        User customer = orders.customer();
        JsonNode body = read(buy(customer, SubscriptionFixtures.MONTHLY).andExpect(status().isCreated()));
        mockMvc.perform(get(API + "/me").with(as(customer)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.member").value(false))
                .andExpect(jsonPath("$.planName").doesNotExist())
                .andExpect(jsonPath("$.pending.publicId").value(body.get("publicId").asText()))
                .andExpect(jsonPath("$.pending.payment.qrString").isNotEmpty());
        UserSubscription period = find(customer, body);

        assertThat(confirm(period)).isEqualTo(PaymentOutcome.APPLIED);

        UserSubscription paid = subscriptions.reload(period);
        assertThat(paid.getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(membershipService.isMember(customer.getId(), clock.instant())).isTrue();
        mockMvc.perform(get(API + "/me").with(as(customer)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.member").value(true))
                .andExpect(jsonPath("$.planName").value("Monthly"))
                .andExpect(jsonPath("$.freeCityDelivery").value(true))
                .andExpect(jsonPath("$.memberUntil").value(paid.getEndDate().toString()))
                .andExpect(jsonPath("$.pending").doesNotExist());
        mockMvc.perform(get(API + "/" + period.getPublicId()).with(as(customer)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.startDate").value(paid.getStartDate().toString()))
                .andExpect(jsonPath("$.endDate").value(paid.getEndDate().toString()))
                .andExpect(jsonPath("$.payment.status").value("SUCCESS"))
                .andExpect(jsonPath("$.payment.qrString").doesNotExist());
        // paid: buying again is allowed (an early renewal)
        buy(customer, SubscriptionFixtures.MONTHLY).andExpect(status().isCreated());
    }

    @Test
    void buy_notCustomer_403() throws Exception {
        buy(system.user(Role.ADMIN), SubscriptionFixtures.MONTHLY).andExpect(status().isForbidden());
        mockMvc.perform(post(API).contentType(APPLICATION_JSON)
                        .content(json(Map.of("planId", SubscriptionFixtures.MONTHLY))))
                .andExpect(status().isUnauthorized());
    }

    // ---- cancel unpaid -------------------------------------------------------------------------------

    @Test
    void cancelUnpaid_paymentCancelled() throws Exception {
        User customer = orders.customer();
        JsonNode body = read(buy(customer, SubscriptionFixtures.MONTHLY).andExpect(status().isCreated()));
        UserSubscription period = find(customer, body);

        mockMvc.perform(post(API + "/" + period.getPublicId() + "/cancel").with(as(customer)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.cancelledAt").isNotEmpty())
                .andExpect(jsonPath("$.payment.status").value("CANCELLED"))
                .andExpect(jsonPath("$.payment.qrString").doesNotExist());

        UserSubscription cancelled = subscriptions.reload(period);
        assertThat(cancelled.getStatus()).isEqualTo(SubscriptionStatus.CANCELLED);
        assertThat(cancelled.getCancelledAt()).isNotNull();
        assertThat(cancelled.getCancelledBy()).isNull();
        assertThat(subscriptions.payment(period).getStatus()).isEqualTo(PaymentStatus.CANCELLED);
        // twice → 409; and a new purchase is possible again
        mockMvc.perform(post(API + "/" + period.getPublicId() + "/cancel").with(as(customer)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SUBSCRIPTION_NOT_CANCELLABLE"));
        buy(customer, SubscriptionFixtures.MONTHLY).andExpect(status().isCreated());
    }

    @Test
    void cancelUnpaid_paid_409() throws Exception {
        User customer = orders.customer();
        UserSubscription paid = subscriptions.member(customer);

        mockMvc.perform(post(API + "/" + paid.getPublicId() + "/cancel").with(as(customer)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SUBSCRIPTION_NOT_CANCELLABLE"));

        assertThat(subscriptions.reload(paid).getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(subscriptions.payment(paid).getStatus()).isEqualTo(PaymentStatus.SUCCESS);
    }

    @Test
    void cancelUnpaid_otherCustomer_404() throws Exception {
        UserSubscription theirs = subscriptions.pending(orders.customer());

        mockMvc.perform(post(API + "/" + theirs.getPublicId() + "/cancel").with(as(orders.customer())))
                .andExpect(status().isNotFound());

        assertThat(subscriptions.reload(theirs).getStatus()).isEqualTo(SubscriptionStatus.PENDING);
        assertThat(subscriptions.payment(theirs).getStatus()).isEqualTo(PaymentStatus.PENDING);
    }

    // ---- mine --------------------------------------------------------------------------------------

    @Test
    void me_notMember_nothing() throws Exception {
        mockMvc.perform(get(API + "/me").with(as(orders.customer())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.member").value(false))
                .andExpect(jsonPath("$.memberUntil").doesNotExist())
                .andExpect(jsonPath("$.freeCityDelivery").value(false))
                .andExpect(jsonPath("$.pending").doesNotExist());
    }

    @Test
    void history_mine_newestFirst() throws Exception {
        User customer = orders.customer();
        Instant now = clock.instant();
        UserSubscription old = subscriptions.period(customer, subscriptions.monthly(), SubscriptionStatus.EXPIRED,
                now.minus(Duration.ofDays(60)), now.minus(Duration.ofDays(30)));
        UserSubscription current = subscriptions.member(customer, subscriptions.yearly());
        UserSubscription pending = subscriptions.pending(customer);
        subscriptions.pending(orders.customer()); // someone else's

        mockMvc.perform(get(API).param("size", "2").param("sort", "createdAt,asc").with(as(customer)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].publicId").value(pending.getPublicId().toString()))
                .andExpect(jsonPath("$.content[0].status").value("PENDING"))
                .andExpect(jsonPath("$.content[1].publicId").value(current.getPublicId().toString()))
                .andExpect(jsonPath("$.content[1].planName").value("Yearly"))
                .andExpect(jsonPath("$.content[1].id").doesNotExist());
        mockMvc.perform(get(API).param("page", "1").param("size", "2").with(as(customer)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].publicId").value(old.getPublicId().toString()))
                .andExpect(jsonPath("$.content[0].status").value("EXPIRED"));
    }

    @Test
    void subscriptionDetail_otherCustomer_404() throws Exception {
        User owner = orders.customer();
        UserSubscription theirs = subscriptions.pending(owner);

        mockMvc.perform(get(API + "/" + theirs.getPublicId()).with(as(orders.customer())))
                .andExpect(status().isNotFound());
        mockMvc.perform(get(API + "/" + UUID.randomUUID()).with(as(owner)))
                .andExpect(status().isNotFound());
        mockMvc.perform(get(API + "/" + theirs.getPublicId()).with(as(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.payment.status").value("PENDING"))
                .andExpect(jsonPath("$.payment.publicId").value(subscriptions.payment(theirs).getPublicId()
                        .toString()));
    }

    // ---- helpers -------------------------------------------------------------------------------

    private ResultActions buy(User customer, UUID planId) throws Exception {
        return mockMvc.perform(post(API).with(as(customer)).contentType(APPLICATION_JSON)
                .content(json(Map.of("planId", planId))));
    }

    private Callable<MockHttpServletResponse> buyAfter(CountDownLatch start, User customer) {
        return () -> {
            start.await();
            return buy(customer, SubscriptionFixtures.MONTHLY).andReturn().getResponse();
        };
    }

    private void deactivate(SubscriptionPlan plan) throws Exception {
        mockMvc.perform(delete("/api/admin/subscription-plans/" + plan.getPublicId())
                        .with(as(system.user(Role.ADMIN))))
                .andExpect(status().isNoContent());
    }

    private UserSubscription find(User customer, JsonNode body) {
        return subscriptionRepository.findByPublicIdAndUserId(UUID.fromString(body.get("publicId").asText()),
                customer.getId()).orElseThrow();
    }

    /** The customer pays the KHQR (what "simulate payment" does; simulation is off in the shared context). */
    private PaymentOutcome confirm(UserSubscription period) {
        Payment payment = subscriptions.payment(period);
        if (fakeBakong.findPaid(payment.getProviderRef()).isEmpty()) {
            subscriptions.payAtBakong(period);
        }
        GatewayPayment paid = fakeBakong.findPaid(payment.getProviderRef()).orElseThrow();
        return processor.confirm(new PaymentConfirmation(PaymentEventSource.SIMULATED, payment.getProvider(),
                payment.getProviderRef(), paid.transactionRef(), paid.amount(), paid.currency(),
                clock.instant().truncatedTo(ChronoUnit.MICROS), paid.raw(), null));
    }

    private JsonNode read(ResultActions result) throws Exception {
        return objectMapper.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
