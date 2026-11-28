package com.psar.loyalty.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.psar.audit.entity.AuditAction;
import com.psar.audit.entity.AuditLog;
import com.psar.audit.service.AuditEntity;
import com.psar.catalog.entity.Product;
import com.psar.loyalty.entity.Reward;
import com.psar.support.CatalogFixtures;
import com.psar.support.IntegrationTest;
import com.psar.support.LoyaltyFixtures;
import com.psar.support.SystemFixtures;
import com.psar.support.TestAuth;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** /api/admin/rewards: CRUD, validation per type, stock, audit, ADMIN only. */
class AdminRewardControllerTest extends IntegrationTest {

    private static final String ADMIN = "/api/admin/rewards";

    @Autowired
    private CatalogFixtures catalog;
    @Autowired
    private LoyaltyFixtures loyalty;
    @Autowired
    private SystemFixtures system;

    private User admin;

    @BeforeEach
    void setUp() {
        admin = system.user(Role.ADMIN);
    }

    @Test
    void rewards_eachTypeValidated() throws Exception {
        Product product = catalog.product(catalog.category("Reward cat " + shortId()), "Free mango", "2.50", 5, 1);

        create(body("FREE_PRODUCT", 80, b -> b.put("productId", product.getPublicId())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.rewardType").value("FREE_PRODUCT"))
                .andExpect(jsonPath("$.product.publicId").value(product.getPublicId().toString()))
                .andExpect(jsonPath("$.product.slug").value(product.getSlug()))
                .andExpect(jsonPath("$.discountAmount").doesNotExist())
                .andExpect(jsonPath("$.stock").doesNotExist())
                .andExpect(jsonPath("$.voucherValidDays").value(30))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.id").doesNotExist());
        create(body("DISCOUNT_VOUCHER", 100, b -> {
            b.put("discountAmount", "5");
            b.put("stock", 10);
            b.put("voucherValidDays", 14);
        })).andExpect(status().isCreated())
                .andExpect(jsonPath("$.discountAmount").value(5.00))
                .andExpect(jsonPath("$.stock").value(10))
                .andExpect(jsonPath("$.voucherValidDays").value(14))
                .andExpect(jsonPath("$.product").doesNotExist());
        create(body("FREE_DELIVERY", 50, b -> b.put("stock", 0)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.stock").value(0));

        // type rules: 422 BUSINESS_RULE with the field
        expect422(body("FREE_PRODUCT", 80, b -> { }), "productId");
        expect422(body("FREE_PRODUCT", 80, b -> b.put("productId", UUID.randomUUID())), "productId");
        expect422(body("FREE_PRODUCT", 80, b -> {
            b.put("productId", product.getPublicId());
            b.put("discountAmount", "1");
        }), "discountAmount");
        expect422(body("DISCOUNT_VOUCHER", 100, b -> { }), "discountAmount");
        expect422(body("DISCOUNT_VOUCHER", 100, b -> b.put("discountAmount", "0")), "discountAmount");
        expect422(body("DISCOUNT_VOUCHER", 100, b -> {
            b.put("discountAmount", "5");
            b.put("productId", product.getPublicId());
        }), "productId");
        expect422(body("FREE_DELIVERY", 50, b -> b.put("discountAmount", "5")), "discountAmount");
        expect422(body("FREE_DELIVERY", 50, b -> b.put("productId", product.getPublicId())), "productId");

        // bean validation: 400
        create(body("FREE_DELIVERY", 0, b -> { })).andExpect(status().isBadRequest());
        create(body("FREE_DELIVERY", 50, b -> b.put("stock", -1))).andExpect(status().isBadRequest());
        create(body("FREE_DELIVERY", 50, b -> b.put("voucherValidDays", 0))).andExpect(status().isBadRequest());
        create(body("FREE_DELIVERY", 50, b -> b.remove("name"))).andExpect(status().isBadRequest());
    }

    @Test
    void rewards_manager_403() throws Exception {
        User manager = system.user(Role.MANAGER);
        Reward reward = loyalty.freeDeliveryReward(50);
        mockMvc.perform(get(ADMIN).with(TestAuth.as(manager))).andExpect(status().isForbidden());
        mockMvc.perform(post(ADMIN).with(TestAuth.as(manager)).contentType(APPLICATION_JSON)
                .content(json(body("FREE_DELIVERY", 50, b -> { })))).andExpect(status().isForbidden());
        mockMvc.perform(put(ADMIN + "/" + reward.getPublicId()).with(TestAuth.as(manager))
                .contentType(APPLICATION_JSON).content(json(body("FREE_DELIVERY", 50, b -> { }))))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete(ADMIN + "/" + reward.getPublicId()).with(TestAuth.as(manager)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(ADMIN).with(TestAuth.as(system.user(Role.STAFF)))).andExpect(status().isForbidden());
        mockMvc.perform(get(ADMIN).with(TestAuth.as(system.user(Role.CUSTOMER)))).andExpect(status().isForbidden());
        mockMvc.perform(get(ADMIN)).andExpect(status().isUnauthorized());
        assertThat(loyalty.reload(reward).isActive()).isTrue();
    }

    @Test
    void updateReward_fieldsAndStock_auditedAndVouchersUnchanged() throws Exception {
        Reward reward = loyalty.discountReward(100, "5.00", 3);
        User customer = system.user(Role.CUSTOMER);
        var voucher = loyalty.voucher(customer, reward);

        mockMvc.perform(put(ADMIN + "/" + reward.getPublicId()).with(TestAuth.as(admin)).contentType(APPLICATION_JSON)
                        .content(json(body("DISCOUNT_VOUCHER", 120, b -> {
                            b.put("name", "Bigger voucher");
                            b.put("discountAmount", "7.50");
                            b.put("stock", 8);
                        }))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Bigger voucher"))
                .andExpect(jsonPath("$.pointsCost").value(120))
                .andExpect(jsonPath("$.discountAmount").value(7.50))
                .andExpect(jsonPath("$.stock").value(8));
        Reward reloaded = loyalty.reload(reward);
        assertThat(reloaded.getStock()).isEqualTo(8);
        assertThat(reloaded.getDiscountAmount()).isEqualByComparingTo("7.50");
        // the voucher already redeemed keeps its copy
        assertThat(loyalty.reload(voucher).getDiscountAmount()).isEqualByComparingTo("5.00");

        // empty stock = unlimited
        mockMvc.perform(put(ADMIN + "/" + reward.getPublicId()).with(TestAuth.as(admin)).contentType(APPLICATION_JSON)
                        .content(json(body("DISCOUNT_VOUCHER", 120, b -> b.put("discountAmount", "7.50")))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stock").doesNotExist());
        assertThat(loyalty.reload(reward).getStock()).isNull();

        mockMvc.perform(delete(ADMIN + "/" + reward.getPublicId()).with(TestAuth.as(admin)))
                .andExpect(status().isNoContent());
        assertThat(loyalty.reload(reward).isActive()).isFalse();
        mockMvc.perform(get(ADMIN + "/" + reward.getPublicId()).with(TestAuth.as(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));

        List<AuditLog> rows = system.auditRows(AuditEntity.REWARD, reward.getPublicId().toString());
        assertThat(rows).extracting(AuditLog::getAction)
                .containsExactly(AuditAction.UPDATE, AuditAction.UPDATE, AuditAction.UPDATE);

        mockMvc.perform(get(ADMIN + "/" + UUID.randomUUID()).with(TestAuth.as(admin)))
                .andExpect(status().isNotFound());
    }

    @Test
    void createReward_audited() throws Exception {
        JsonNode created = read(create(body("FREE_DELIVERY", 40, b -> { })).andExpect(status().isCreated()));
        String publicId = created.get("publicId").asText();
        assertThat(system.auditRows(AuditEntity.REWARD, publicId)).extracting(AuditLog::getAction)
                .containsExactly(AuditAction.CREATE);

        mockMvc.perform(get(ADMIN).param("type", "FREE_DELIVERY").param("q", created.get("name").asText())
                        .with(TestAuth.as(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].publicId").value(publicId));
    }

    // ---- helpers -------------------------------------------------------------------------------

    private ResultActions create(Map<String, Object> body) throws Exception {
        return mockMvc.perform(post(ADMIN).with(TestAuth.as(admin)).contentType(APPLICATION_JSON).content(json(body)));
    }

    private void expect422(Map<String, Object> body, String field) throws Exception {
        create(body).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("BUSINESS_RULE"))
                .andExpect(jsonPath("$.details." + field).exists());
    }

    private static Map<String, Object> body(String type, int pointsCost, Consumer<Map<String, Object>> customize) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", "Reward " + shortId());
        body.put("rewardType", type);
        body.put("pointsCost", pointsCost);
        customize.accept(body);
        return body;
    }

    private JsonNode read(ResultActions result) throws Exception {
        return objectMapper.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private static String shortId() {
        return UUID.randomUUID().toString().substring(0, 8);
    }
}
