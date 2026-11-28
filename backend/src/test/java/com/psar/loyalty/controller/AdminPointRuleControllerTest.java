package com.psar.loyalty.controller;

import com.psar.audit.service.AuditEntity;
import com.psar.loyalty.repository.PointRuleRepository;
import com.psar.support.IntegrationTest;
import com.psar.support.SystemFixtures;
import com.psar.support.TestAuth;
import com.psar.user.entity.Role;
import com.psar.user.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AdminPointRuleControllerTest extends IntegrationTest {

    private static final String URL = "/api/admin/point-rules";

    @Autowired
    private SystemFixtures system;

    @Autowired
    private PointRuleRepository pointRuleRepository;

    private User admin;

    @BeforeEach
    void setUp() {
        admin = system.user(Role.ADMIN);
    }

    @Test
    void list_seededRules_lowestFirst() throws Exception {
        mockMvc.perform(get(URL).with(TestAuth.as(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].minAmount").value(50.00))
                .andExpect(jsonPath("$.content[0].points").value(1))
                .andExpect(jsonPath("$.content[0].memberPoints").value(2))
                .andExpect(jsonPath("$.content[1].minAmount").value(100.00))
                .andExpect(jsonPath("$.content[0].id").doesNotExist());
    }

    @Test
    void createUpdateDeactivate_auditedAndUnique() throws Exception {
        send(post(URL), rule("200", 10, 20, null))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.minAmount").value(200.00))
                .andExpect(jsonPath("$.active").value(true));
        send(post(URL), rule("200.00", 1, 1, null))
                .andExpect(status().isConflict());

        // rename 200 → 150 (and change the points); 100 is taken
        send(put(URL + "/200.00"), rule("100.00", 1, 1, null)).andExpect(status().isConflict());
        send(put(URL + "/200"), rule("150.00", 8, 9, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.minAmount").value(150.00))
                .andExpect(jsonPath("$.points").value(8));
        assertThat(pointRuleRepository.findByMinAmount(new BigDecimal("150.00")).orElseThrow().getMemberPoints())
                .isEqualTo(9);

        mockMvc.perform(delete(URL + "/150.00").with(TestAuth.as(admin))).andExpect(status().isNoContent());
        assertThat(pointRuleRepository.findByMinAmount(new BigDecimal("150")).orElseThrow().isActive()).isFalse();
        mockMvc.perform(delete(URL + "/999.00").with(TestAuth.as(admin))).andExpect(status().isNotFound());

        assertThat(system.auditRows(AuditEntity.POINT_RULE, "200.00")).hasSize(2); // create, rename
        assertThat(system.auditRows(AuditEntity.POINT_RULE, "150.00")).hasSize(1); // deactivate
    }

    @Test
    void create_invalid_400() throws Exception {
        send(post(URL), rule("-1.00", 1, 1, null)).andExpect(status().isBadRequest());
        send(post(URL), rule("10.00", -1, 1, null)).andExpect(status().isBadRequest());
        send(post(URL), rule("10.001", 1, 1, null)).andExpect(status().isBadRequest());
    }

    @Test
    void pointRules_manager_403() throws Exception {
        User manager = system.user(Role.MANAGER);
        mockMvc.perform(get(URL).with(TestAuth.as(manager))).andExpect(status().isForbidden());
        mockMvc.perform(post(URL).with(TestAuth.as(manager)).contentType(MediaType.APPLICATION_JSON)
                .content(json(rule("300.00", 1, 1, null)))).andExpect(status().isForbidden());
        mockMvc.perform(delete(URL + "/50.00").with(TestAuth.as(manager))).andExpect(status().isForbidden());
        mockMvc.perform(get(URL).with(TestAuth.as(system.user(Role.CUSTOMER)))).andExpect(status().isForbidden());
        assertThat(pointRuleRepository.findByMinAmount(new BigDecimal("50.00")).orElseThrow().isActive()).isTrue();
    }

    private ResultActions send(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request,
                               Map<String, Object> body) throws Exception {
        return mockMvc.perform(request.with(TestAuth.as(admin)).contentType(MediaType.APPLICATION_JSON)
                .content(json(body)));
    }

    private static Map<String, Object> rule(String minAmount, int points, int memberPoints, Boolean active) {
        Map<String, Object> body = new HashMap<>();
        body.put("minAmount", new BigDecimal(minAmount));
        body.put("points", points);
        body.put("memberPoints", memberPoints);
        body.put("active", active);
        return body;
    }
}
