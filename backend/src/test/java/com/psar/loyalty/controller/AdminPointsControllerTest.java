package com.psar.loyalty.controller;

import com.psar.audit.entity.AuditLog;
import com.psar.audit.service.AuditEntity;
import com.psar.loyalty.entity.PointTransaction;
import com.psar.loyalty.entity.PointTransactionType;
import com.psar.support.IntegrationTest;
import com.psar.support.LoyaltyFixtures;
import com.psar.support.OrderFixtures;
import com.psar.support.SystemFixtures;
import com.psar.support.TestAuth;
import com.psar.user.entity.Role;
import com.psar.user.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AdminPointsControllerTest extends IntegrationTest {

    @Autowired
    private OrderFixtures orders;

    @Autowired
    private SystemFixtures system;

    @Autowired
    private LoyaltyFixtures loyalty;

    private User admin;
    private User manager;
    private User customer;

    @BeforeEach
    void setUp() {
        admin = system.user(Role.ADMIN);
        manager = system.user(Role.MANAGER);
        customer = orders.customer();
    }

    @Test
    void adjust_positive_lotAddedAndAudited() throws Exception {
        adjust(customer, 200, "  Sorry for the late delivery ", admin)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(200))
                .andExpect(jsonPath("$.note").value("Sorry for the late delivery"));

        PointTransaction row = loyalty.transactions(customer).getFirst();
        assertThat(row.getType()).isEqualTo(PointTransactionType.ADJUST);
        assertThat(row.getPoints()).isEqualTo(200);
        assertThat(row.getRemaining()).isEqualTo(200);
        assertThat(row.getCreatedBy()).isEqualTo(admin.getId());
        assertThat(row.getNote()).isEqualTo("Sorry for the late delivery");

        List<AuditLog> audit = system.auditRows(AuditEntity.POINTS_ADJUSTMENT, customer.getPublicId().toString());
        assertThat(audit).hasSize(1);
        assertThat(audit.getFirst().getUserId()).isEqualTo(admin.getId());
        assertThat(audit.getFirst().getDetails()).containsEntry("delta", 200).containsEntry("balanceAfter", 200);
    }

    @Test
    void adjust_negativeBelowZero_409() throws Exception {
        loyalty.givePoints(customer, 5);

        adjust(customer, -6, "Correction", admin)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_POINTS"));

        assertThat(loyalty.balance(customer)).isEqualTo(5);
        assertThat(loyalty.transactions(customer)).hasSize(1);
        assertThat(system.auditRows(AuditEntity.POINTS_ADJUSTMENT, customer.getPublicId().toString())).isEmpty();

        adjust(customer, -5, "Correction", admin).andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(0));
        assertThat(loyalty.ledgerSum(customer)).isZero();
    }

    @Test
    void adjust_requiresNote_422() throws Exception {
        adjust(customer, 10, "   ", admin)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.details.note").exists());
        adjust(customer, 10, null, admin).andExpect(status().isUnprocessableEntity());
        adjust(customer, 0, "zero", admin)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.details.delta").exists());

        assertThat(loyalty.balance(customer)).isZero();
    }

    @Test
    void adjust_managerOrStaff_403() throws Exception {
        adjust(customer, 10, "x", manager).andExpect(status().isForbidden());
        adjust(customer, 10, "x", system.user(Role.STAFF)).andExpect(status().isForbidden());
        adjust(customer, 10, "x", orders.customer()).andExpect(status().isForbidden());
        assertThat(loyalty.balance(customer)).isZero();
    }

    @Test
    void adjust_unknownUser_404() throws Exception {
        mockMvc.perform(post("/api/admin/users/" + UUID.randomUUID() + "/points").with(TestAuth.as(admin))
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("delta", 1, "note", "x"))))
                .andExpect(status().isNotFound());
    }

    @Test
    void history_managerSeesBalanceAndRows_staff403() throws Exception {
        loyalty.givePoints(customer, 7);
        adjust(customer, -2, "Correction", admin).andExpect(status().isOk());

        mockMvc.perform(get("/api/admin/users/" + customer.getPublicId() + "/points").with(TestAuth.as(manager)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userPublicId").value(customer.getPublicId().toString()))
                .andExpect(jsonPath("$.balance").value(5))
                .andExpect(jsonPath("$.transactions.totalElements").value(2))
                .andExpect(jsonPath("$.transactions.content[0].points").value(-2))
                .andExpect(jsonPath("$.transactions.content[0].note").value("Correction"))
                .andExpect(jsonPath("$.transactions.content[1].points").value(7))
                .andExpect(content().string(not(containsString("\"id\""))))
                .andExpect(content().string(not(containsString("userId"))));

        mockMvc.perform(get("/api/admin/users/" + customer.getPublicId() + "/points")
                        .with(TestAuth.as(system.user(Role.STAFF))))
                .andExpect(status().isForbidden());
    }

    private ResultActions adjust(User target, int delta, String note, User as) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("delta", delta);
        body.put("note", note);
        return mockMvc.perform(post("/api/admin/users/" + target.getPublicId() + "/points").with(TestAuth.as(as))
                .contentType(MediaType.APPLICATION_JSON).content(json(body)));
    }
}
