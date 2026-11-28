package com.psar.subscription.controller;

import com.psar.audit.entity.AuditLog;
import com.psar.audit.service.AuditEntity;
import com.psar.payment.entity.Payment;
import com.psar.payment.entity.PaymentStatus;
import com.psar.subscription.entity.SubscriptionPlan;
import com.psar.subscription.entity.SubscriptionStatus;
import com.psar.subscription.entity.UserSubscription;
import com.psar.subscription.service.MembershipService;
import com.psar.support.IntegrationTest;
import com.psar.support.OrderFixtures;
import com.psar.support.SubscriptionFixtures;
import com.psar.support.SystemFixtures;
import com.psar.user.entity.Role;
import com.psar.user.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.psar.support.TestAuth.as;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AdminSubscriptionControllerTest extends IntegrationTest {

    @Autowired
    private SubscriptionFixtures subscriptions;

    @Autowired
    private OrderFixtures orders;

    @Autowired
    private SystemFixtures system;

    @Autowired
    private MembershipService membershipService;

    private User admin;
    private User manager;

    @BeforeEach
    void setUp() {
        admin = system.user(Role.ADMIN);
        manager = system.user(Role.MANAGER);
    }

    @Test
    void adminCancel_latestPeriod_refundFlaggedAndNotMember() throws Exception {
        User customer = orders.customer();
        UserSubscription period = subscriptions.member(customer);
        Payment payment = subscriptions.payment(period);

        cancel(period, "  Customer asked for a refund ", admin)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.cancelReason").value("Customer asked for a refund"))
                .andExpect(jsonPath("$.cancelledBy.email").value(admin.getEmail()))
                .andExpect(jsonPath("$.cancelledAt").exists())
                .andExpect(jsonPath("$.user.publicId").value(customer.getPublicId().toString()))
                .andExpect(jsonPath("$.payment.publicId").value(payment.getPublicId().toString()))
                .andExpect(jsonPath("$.payment.status").value("SUCCESS"))
                .andExpect(jsonPath("$.payment.refundRequired").value(true));

        UserSubscription cancelled = subscriptions.reload(period);
        assertThat(cancelled.getStatus()).isEqualTo(SubscriptionStatus.CANCELLED);
        assertThat(cancelled.getCancelledBy()).isEqualTo(admin.getId());
        assertThat(subscriptions.payment(period).isRefundRequired()).isTrue();
        assertThat(membershipService.isMember(customer.getId(), clock.instant())).isFalse();

        List<AuditLog> audit = system.auditRows(AuditEntity.SUBSCRIPTION, period.getPublicId().toString());
        assertThat(audit).singleElement().satisfies(row -> {
            assertThat(row.getUserId()).isEqualTo(admin.getId());
            assertThat(row.getDetails().toString()).contains("CANCELLED").contains("Customer asked for a refund");
        });

        // a second cancel: not ACTIVE any more
        cancel(period, "again", admin).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SUBSCRIPTION_NOT_CANCELLABLE"));

        // the existing hand-refund flow finishes it
        mockMvc.perform(post("/api/admin/payments/" + payment.getPublicId() + "/refunded").with(as(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("reason", "Returned by ABA transfer"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUNDED"));
        assertThat(subscriptions.payment(period).getStatus()).isEqualTo(PaymentStatus.REFUNDED);
    }

    @Test
    void adminCancel_stackedLatest_membershipShortened() throws Exception {
        User customer = orders.customer();
        UserSubscription current = subscriptions.member(customer);
        UserSubscription renewal = subscriptions.member(customer, subscriptions.yearly(), current.getEndDate(),
                UserSubscription.endFor(current.getEndDate(), 12));

        cancel(renewal, "Bought by mistake", admin).andExpect(status().isOk())
                .andExpect(jsonPath("$.payment.refundRequired").value(true));

        var membership = membershipService.membership(customer.getId(), clock.instant());
        assertThat(membership.member()).isTrue();
        assertThat(membership.memberUntil()).isEqualTo(current.getEndDate());
        assertThat(subscriptions.reload(current).getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(subscriptions.payment(current).isRefundRequired()).isFalse();
        // now the current one is the latest and can be cancelled too
        cancel(current, "Leaving the country", admin).andExpect(status().isOk());
        assertThat(membershipService.isMember(customer.getId(), clock.instant())).isFalse();
    }

    @Test
    void adminCancel_notLatest_409() throws Exception {
        Instant now = clock.instant();
        SubscriptionPlan monthly = subscriptions.monthly();
        User customer = orders.customer();
        UserSubscription current = subscriptions.member(customer);
        UserSubscription renewal = subscriptions.member(customer, monthly, current.getEndDate(),
                UserSubscription.endFor(current.getEndDate(), 1));

        cancel(current, "Refund", admin)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SUBSCRIPTION_NOT_CANCELLABLE"));
        assertThat(subscriptions.reload(current).getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(subscriptions.reload(renewal).getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(subscriptions.payment(current).isRefundRequired()).isFalse();
        assertThat(system.auditRows(AuditEntity.SUBSCRIPTION, current.getPublicId().toString())).isEmpty();

        // unpaid, and ended (even before the expiry job ran): not cancellable here either
        UserSubscription unpaid = subscriptions.pending(customer);
        cancel(unpaid, "Refund", admin).andExpect(status().isConflict());
        User ended = orders.customer();
        UserSubscription endedPeriod = subscriptions.member(ended, monthly, now.minus(Duration.ofDays(31)),
                now.minus(Duration.ofMinutes(5)));
        cancel(endedPeriod, "Refund", admin).andExpect(status().isConflict());

        cancel(UUID.randomUUID(), "Refund", admin).andExpect(status().isNotFound());
    }

    @Test
    void adminCancel_manager_403() throws Exception {
        User customer = orders.customer();
        UserSubscription period = subscriptions.member(customer);

        cancel(period, "Refund", manager).andExpect(status().isForbidden());
        cancel(period, "Refund", system.user(Role.STAFF)).andExpect(status().isForbidden());
        cancel(period, "Refund", customer).andExpect(status().isForbidden());

        assertThat(subscriptions.reload(period).getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(subscriptions.payment(period).isRefundRequired()).isFalse();
    }

    @Test
    void adminCancel_noReason_422() throws Exception {
        User customer = orders.customer();
        UserSubscription period = subscriptions.member(customer);

        cancel(period, "   ", admin)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.details.reason").exists());
        cancel(period, null, admin).andExpect(status().isUnprocessableEntity());

        assertThat(subscriptions.reload(period).getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(subscriptions.payment(period).isRefundRequired()).isFalse();
    }

    @Test
    void list_filtersByStatusAndUser_managerAllowedStaff403() throws Exception {
        User customer = orders.customer();
        UserSubscription active = subscriptions.member(customer);
        UserSubscription pending = subscriptions.pending(customer);
        subscriptions.member(orders.customer());

        mockMvc.perform(get("/api/admin/subscriptions").param("user", customer.getPublicId().toString())
                        .with(as(manager)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].publicId").value(pending.getPublicId().toString()))
                .andExpect(jsonPath("$.content[0].status").value("PENDING"))
                .andExpect(jsonPath("$.content[1].publicId").value(active.getPublicId().toString()))
                .andExpect(jsonPath("$.content[1].user.email").value(customer.getEmail()))
                .andExpect(jsonPath("$.content[1].planName").value("Monthly"))
                .andExpect(jsonPath("$.content[1].pricePaid").value(4.99))
                .andExpect(content().string(not(containsString("\"id\""))))
                .andExpect(content().string(not(containsString("userId"))));

        mockMvc.perform(get("/api/admin/subscriptions").param("user", customer.getPublicId().toString())
                        .param("status", "ACTIVE").with(as(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].publicId").value(active.getPublicId().toString()));

        mockMvc.perform(get("/api/admin/subscriptions").param("user", UUID.randomUUID().toString())
                        .with(as(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));

        mockMvc.perform(get("/api/admin/subscriptions").with(as(system.user(Role.STAFF))))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/subscriptions").with(as(customer)))
                .andExpect(status().isForbidden());
    }

    @Test
    void detail_withPayment() throws Exception {
        User customer = orders.customer();
        UserSubscription period = subscriptions.pending(customer, subscriptions.yearly());
        Payment payment = subscriptions.payment(period);

        mockMvc.perform(get("/api/admin/subscriptions/" + period.getPublicId()).with(as(manager)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.planName").value("Yearly"))
                .andExpect(jsonPath("$.durationMonths").value(12))
                .andExpect(jsonPath("$.expiresAt").exists())
                .andExpect(jsonPath("$.payment.publicId").value(payment.getPublicId().toString()))
                .andExpect(jsonPath("$.payment.status").value("PENDING"))
                .andExpect(jsonPath("$.payment.amount").value(49.99))
                .andExpect(jsonPath("$.payment.qrString").doesNotExist());

        mockMvc.perform(get("/api/admin/subscriptions/" + UUID.randomUUID()).with(as(manager)))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/admin/subscriptions/" + period.getPublicId()).with(as(system.user(Role.STAFF))))
                .andExpect(status().isForbidden());
    }

    @Test
    void userSubscription_membershipAndPeriods() throws Exception {
        User customer = orders.customer();
        UserSubscription current = subscriptions.member(customer);
        Instant renewalEnd = UserSubscription.endFor(current.getEndDate(), 12);
        UserSubscription renewal = subscriptions.member(customer, subscriptions.yearly(), current.getEndDate(),
                renewalEnd);

        mockMvc.perform(get("/api/admin/users/" + customer.getPublicId() + "/subscription").with(as(manager)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userPublicId").value(customer.getPublicId().toString()))
                .andExpect(jsonPath("$.membership.member").value(true))
                .andExpect(jsonPath("$.membership.planName").value("Monthly"))
                .andExpect(jsonPath("$.membership.memberUntil").value(renewalEnd.toString()))
                .andExpect(jsonPath("$.periods.totalElements").value(2))
                .andExpect(jsonPath("$.periods.content[0].publicId").value(renewal.getPublicId().toString()));

        User none = orders.customer();
        mockMvc.perform(get("/api/admin/users/" + none.getPublicId() + "/subscription").with(as(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.membership.member").value(false))
                .andExpect(jsonPath("$.periods.totalElements").value(0));

        mockMvc.perform(get("/api/admin/users/" + UUID.randomUUID() + "/subscription").with(as(admin)))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/admin/users/" + customer.getPublicId() + "/subscription")
                        .with(as(system.user(Role.STAFF))))
                .andExpect(status().isForbidden());
    }

    private ResultActions cancel(UserSubscription period, String reason, User actor) throws Exception {
        return cancel(period.getPublicId(), reason, actor);
    }

    private ResultActions cancel(UUID publicId, String reason, User actor) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("reason", reason);
        return mockMvc.perform(post("/api/admin/subscriptions/" + publicId + "/cancel").with(as(actor))
                .contentType(MediaType.APPLICATION_JSON).content(json(body)));
    }
}
