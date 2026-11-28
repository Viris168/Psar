package com.psar.subscription.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.psar.audit.entity.AuditAction;
import com.psar.audit.entity.AuditLog;
import com.psar.audit.service.AuditEntity;
import com.psar.subscription.entity.SubscriptionPlan;
import com.psar.subscription.entity.UserSubscription;
import com.psar.subscription.repository.SubscriptionPlanRepository;
import com.psar.support.IntegrationTest;
import com.psar.support.OrderFixtures;
import com.psar.support.SubscriptionFixtures;
import com.psar.support.SystemFixtures;
import com.psar.user.entity.Role;
import com.psar.user.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import static com.psar.support.TestAuth.as;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** /api/admin/subscription-plans (ADMIN, audited) and the public /api/public/subscription-plans. */
class AdminSubscriptionPlanControllerTest extends IntegrationTest {

    private static final String ADMIN = "/api/admin/subscription-plans";
    private static final String PUBLIC = "/api/public/subscription-plans";

    @Autowired
    private SystemFixtures system;
    @Autowired
    private OrderFixtures orders;
    @Autowired
    private SubscriptionFixtures subscriptions;
    @Autowired
    private SubscriptionPlanRepository planRepository;

    private User admin;

    @BeforeEach
    void setUp() {
        admin = system.user(Role.ADMIN);
    }

    @Test
    void createPlan_valid_createdAndAudited() throws Exception {
        JsonNode created = read(create(body(12, "60", b -> b.put("freeCityDelivery", false)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.durationMonths").value(12))
                .andExpect(jsonPath("$.price").value(60.00))
                .andExpect(jsonPath("$.pricePerMonth").value(5.00))
                .andExpect(jsonPath("$.freeCityDelivery").value(false))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.id").doesNotExist())
                .andExpect(jsonPath("$.createdBy").doesNotExist()));
        String publicId = created.get("publicId").asText();

        SubscriptionPlan saved = planRepository.findByPublicId(UUID.fromString(publicId)).orElseThrow();
        assertThat(saved.getCreatedBy()).isEqualTo(admin.getId());
        assertThat(saved.getPrice()).isEqualByComparingTo("60.00");
        assertThat(system.auditRows(AuditEntity.SUBSCRIPTION_PLAN, publicId)).extracting(AuditLog::getAction)
                .containsExactly(AuditAction.CREATE);
        mockMvc.perform(get(ADMIN + "/" + publicId).with(as(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value(created.get("name").asText()));
    }

    @Test
    void createPlan_nameTaken_409() throws Exception {
        create(body(1, "3.00", b -> b.put("name", "monthly")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));
        SubscriptionPlan other = subscriptions.plan(1, "2.00");
        mockMvc.perform(put(ADMIN + "/" + other.getPublicId()).with(as(admin)).contentType(APPLICATION_JSON)
                        .content(json(body(1, "2.00", b -> b.put("name", "Yearly")))))
                .andExpect(status().isConflict());
        // keeping its own name is fine
        mockMvc.perform(put(ADMIN + "/" + other.getPublicId()).with(as(admin)).contentType(APPLICATION_JSON)
                        .content(json(body(1, "2.50", b -> b.put("name", other.getName())))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.price").value(2.50));
    }

    @Test
    void plans_durationNotOneOrTwelve_422() throws Exception {
        expect422(body(6, "20.00", b -> { }), "durationMonths");
        expect422(body(0, "20.00", b -> { }), "durationMonths");
        expect422(body(1, "0", b -> { }), "price");
        expect422(body(1, "-1.00", b -> { }), "price");
        // bean validation: 400
        create(body(1, "1.999", b -> { })).andExpect(status().isBadRequest());
        create(body(1, "1.99", b -> b.remove("name"))).andExpect(status().isBadRequest());
        create(body(1, "1.99", b -> b.remove("durationMonths"))).andExpect(status().isBadRequest());
        create(body(1, "1.99", b -> b.remove("price"))).andExpect(status().isBadRequest());

        SubscriptionPlan plan = subscriptions.plan(1, "2.00");
        mockMvc.perform(put(ADMIN + "/" + plan.getPublicId()).with(as(admin)).contentType(APPLICATION_JSON)
                        .content(json(body(3, "2.00", b -> { }))))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.details.durationMonths").exists());
        assertThat(reload(plan).getDurationMonths()).isEqualTo(1);
    }

    @Test
    void plans_manager_403() throws Exception {
        SubscriptionPlan plan = subscriptions.plan(1, "2.00");
        User manager = system.user(Role.MANAGER);
        mockMvc.perform(get(ADMIN).with(as(manager))).andExpect(status().isForbidden());
        mockMvc.perform(post(ADMIN).with(as(manager)).contentType(APPLICATION_JSON)
                .content(json(body(1, "2.00", b -> { })))).andExpect(status().isForbidden());
        mockMvc.perform(put(ADMIN + "/" + plan.getPublicId()).with(as(manager)).contentType(APPLICATION_JSON)
                .content(json(body(1, "9.00", b -> { })))).andExpect(status().isForbidden());
        mockMvc.perform(delete(ADMIN + "/" + plan.getPublicId()).with(as(manager)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(ADMIN).with(as(system.user(Role.STAFF)))).andExpect(status().isForbidden());
        mockMvc.perform(get(ADMIN).with(as(orders.customer()))).andExpect(status().isForbidden());
        mockMvc.perform(get(ADMIN)).andExpect(status().isUnauthorized());
        assertThat(reload(plan).isActive()).isTrue();
        assertThat(reload(plan).getPrice()).isEqualByComparingTo("2.00");
    }

    @Test
    void updateAndDeactivatePlan_audited() throws Exception {
        SubscriptionPlan plan = subscriptions.plan(1, "2.00");

        mockMvc.perform(put(ADMIN + "/" + plan.getPublicId()).with(as(admin)).contentType(APPLICATION_JSON)
                        .content(json(body(12, "24.004", b -> b.put("description", "Longer")))))
                .andExpect(status().isBadRequest());
        mockMvc.perform(put(ADMIN + "/" + plan.getPublicId()).with(as(admin)).contentType(APPLICATION_JSON)
                        .content(json(body(12, "24", b -> {
                            b.put("name", "Renamed " + shortId());
                            b.put("description", "Longer");
                        }))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.durationMonths").value(12))
                .andExpect(jsonPath("$.price").value(24.00))
                .andExpect(jsonPath("$.pricePerMonth").value(2.00))
                .andExpect(jsonPath("$.description").value("Longer"))
                .andExpect(jsonPath("$.freeCityDelivery").value(true)) // omitted = unchanged
                .andExpect(jsonPath("$.active").value(true));

        mockMvc.perform(delete(ADMIN + "/" + plan.getPublicId()).with(as(admin))).andExpect(status().isNoContent());
        mockMvc.perform(delete(ADMIN + "/" + plan.getPublicId()).with(as(admin))).andExpect(status().isNoContent());
        assertThat(reload(plan).isActive()).isFalse();
        mockMvc.perform(get(ADMIN).param("active", "false").param("size", "100").with(as(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[?(@.publicId == '" + plan.getPublicId() + "')]").exists());

        // one UPDATE for the edit, one for the deactivation (the second DELETE changed nothing)
        List<AuditLog> rows = system.auditRows(AuditEntity.SUBSCRIPTION_PLAN, plan.getPublicId().toString());
        assertThat(rows).extracting(AuditLog::getAction).containsExactly(AuditAction.UPDATE, AuditAction.UPDATE);
        mockMvc.perform(get(ADMIN + "/" + UUID.randomUUID()).with(as(admin))).andExpect(status().isNotFound());
    }

    @Test
    void publicPlans_inactiveHidden() throws Exception {
        SubscriptionPlan active = subscriptions.plan(12, "50.00");
        SubscriptionPlan inactive = subscriptions.plan(1, "1.00");
        mockMvc.perform(delete(ADMIN + "/" + inactive.getPublicId()).with(as(admin))).andExpect(status().isNoContent());

        // no login needed; shortest first, then cheapest
        mockMvc.perform(get(PUBLIC))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].publicId").value(SubscriptionFixtures.MONTHLY.toString()))
                .andExpect(jsonPath("$[0].name").value("Monthly"))
                .andExpect(jsonPath("$[0].price").value(4.99))
                .andExpect(jsonPath("$[0].pricePerMonth").value(4.99))
                .andExpect(jsonPath("$[0].freeCityDelivery").value(true))
                .andExpect(jsonPath("$[0].id").doesNotExist())
                .andExpect(jsonPath("$[0].active").doesNotExist())
                .andExpect(jsonPath("$[?(@.publicId == '" + SubscriptionFixtures.YEARLY + "')].pricePerMonth")
                        .value(4.17)) // 49.99 / 12 = 4.1658 → 4.17
                .andExpect(jsonPath("$[?(@.publicId == '" + active.getPublicId() + "')].pricePerMonth")
                        .value(4.17)) // 50 / 12 = 4.1666 → 4.17
                .andExpect(jsonPath("$[?(@.publicId == '" + inactive.getPublicId() + "')]").isEmpty());
    }

    @Test
    void planEdited_boughtPeriodUnchanged() throws Exception {
        SubscriptionPlan plan = subscriptions.plan(1, "3.00");
        User customer = orders.customer();
        UserSubscription paid = subscriptions.member(customer, plan);
        UserSubscription unpaid = subscriptions.pending(orders.customer(), plan);

        mockMvc.perform(put(ADMIN + "/" + plan.getPublicId()).with(as(admin)).contentType(APPLICATION_JSON)
                        .content(json(body(12, "30.00", b -> {
                            b.put("name", "Edited " + shortId());
                            b.put("freeCityDelivery", false);
                        }))))
                .andExpect(status().isOk());

        for (UserSubscription period : List.of(paid, unpaid)) {
            UserSubscription reloaded = subscriptions.reload(period);
            assertThat(reloaded.getPlanName()).isEqualTo(plan.getName());
            assertThat(reloaded.getDurationMonths()).isEqualTo(1);
            assertThat(reloaded.getPricePaid()).isEqualByComparingTo("3.00");
            assertThat(reloaded.isFreeCityDelivery()).isTrue();
        }
        assertThat(subscriptions.reload(paid).getEndDate()).isEqualTo(paid.getEndDate());
        assertThat(subscriptions.payment(unpaid).getAmount()).isEqualByComparingTo("3.00");
        mockMvc.perform(get("/api/subscriptions/" + paid.getPublicId()).with(as(customer)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.planName").value(plan.getName()))
                .andExpect(jsonPath("$.pricePaid").value(3.00))
                .andExpect(jsonPath("$.durationMonths").value(1));
    }

    // ---- helpers -------------------------------------------------------------------------------

    private ResultActions create(Map<String, Object> body) throws Exception {
        return mockMvc.perform(post(ADMIN).with(as(admin)).contentType(APPLICATION_JSON).content(json(body)));
    }

    private void expect422(Map<String, Object> body, String field) throws Exception {
        create(body).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("BUSINESS_RULE"))
                .andExpect(jsonPath("$.details." + field).exists());
    }

    private static Map<String, Object> body(int months, String price, Consumer<Map<String, Object>> customize) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", "Plan " + shortId());
        body.put("durationMonths", months);
        body.put("price", price);
        body.put("description", "Test plan");
        customize.accept(body);
        return body;
    }

    private SubscriptionPlan reload(SubscriptionPlan plan) {
        return planRepository.findById(plan.getId()).orElseThrow();
    }

    private JsonNode read(ResultActions result) throws Exception {
        return objectMapper.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private static String shortId() {
        return UUID.randomUUID().toString().substring(0, 8);
    }
}
