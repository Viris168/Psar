package com.psar.order.controller;

import com.psar.support.CatalogFixtures;
import com.psar.support.IntegrationTest;
import com.psar.support.OrderFixtures;
import com.psar.support.ReportFixtures;
import com.psar.support.TestAuth;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import static com.psar.support.ReportFixtures.BOTH;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Transactional
class AdminSalesReportControllerTest extends IntegrationTest {

    private static final String URL = "/api/admin/reports/sales";
    private static final String DAILY = "?from=2024-01-31&to=2024-02-01&groupBy=DAY";

    @Autowired OrderFixtures orders;
    @Autowired CatalogFixtures catalog;
    @Autowired JdbcTemplate jdbc;

    @ParameterizedTest
    @CsvSource({"MANAGER,DAY,2024-01-31", "ADMIN,MONTH,2024-01-01"})
    void sales_sharedFixture_countsEachDeliveryOnceInLocalTime(String role, String grouping, String first)
            throws Exception {
        var fixture = ReportFixtures.seed(orders, catalog, jdbc);
        jdbc.update("insert into order_status_history(order_id,status,created_at) values (?,'DELIVERED',?)",
                fixture.januaryOrder(), BOTH.endExclusive().minusHours(1));
        jdbc.update("update payments set currency='KHR', amount=32000 where order_id=? and status='SUCCESS'",
                fixture.februaryOrder());

        mockMvc.perform(get(URL).param("from", "2024-01-31").param("to", "2024-02-01")
                        .param("groupBy", grouping).with(TestAuth.asRole(1L, role)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deliveredOrders").value(2))
                .andExpect(jsonPath("$.revenueUsd").value(20.50))
                .andExpect(jsonPath("$.buckets.length()").value(2))
                .andExpect(jsonPath("$.buckets[0].periodStart").value(first))
                .andExpect(jsonPath("$.buckets[0].deliveredOrders").value(1))
                .andExpect(jsonPath("$.buckets[0].revenueUsd").value(12.50))
                .andExpect(jsonPath("$.buckets[1].periodStart").value("2024-02-01"))
                .andExpect(jsonPath("$.buckets[1].deliveredOrders").value(1))
                .andExpect(jsonPath("$.buckets[1].revenueUsd").value(8.00));
    }

    @Test
    void sales_partialMonth_excludesNextMidnightAndRemovesLaterRefund() throws Exception {
        var fixture = ReportFixtures.seed(orders, catalog, jdbc);
        String january = "?from=2024-01-31&to=2024-01-31&groupBy=MONTH";
        report(january).andExpect(jsonPath("$.deliveredOrders").value(1))
                .andExpect(jsonPath("$.revenueUsd").value(12.50));

        report("?from=2024-01-01&to=2024-01-30&groupBy=MONTH")
                .andExpect(jsonPath("$.deliveredOrders").value(0))
                .andExpect(jsonPath("$.revenueUsd").value(0));

        jdbc.update("update orders set status='REFUNDED' where id=?", fixture.januaryOrder());
        report(january).andExpect(jsonPath("$.deliveredOrders").value(0))
                .andExpect(jsonPath("$.revenueUsd").value(0))
                .andExpect(jsonPath("$.buckets.length()").value(1))
                .andExpect(jsonPath("$.buckets[0].periodStart").value("2024-01-01"))
                .andExpect(jsonPath("$.buckets[0].revenueUsd").value(0));
    }

    @Test
    void sales_discountsAndWaivedDelivery_countsZeroTotalAndUsesStoredRevenue() throws Exception {
        var fixture = ReportFixtures.seed(orders, catalog, jdbc);
        jdbc.update("update orders set order_discount=2.25, delivery_fee=0, total_amount=9.25 where id=?",
                fixture.januaryOrder());
        jdbc.update("update orders set reward_discount=7, delivery_fee=0, total_amount=0 where id=?",
                fixture.februaryOrder());

        report(DAILY).andExpect(jsonPath("$.deliveredOrders").value(2))
                .andExpect(jsonPath("$.revenueUsd").value(9.25))
                .andExpect(jsonPath("$.buckets[1].deliveredOrders").value(1))
                .andExpect(jsonPath("$.buckets[1].revenueUsd").value(0));
    }

    @Test
    void sales_yearEndToLeapDay_clipsBothMonthsAndFillsJanuary() throws Exception {
        var fixture = ReportFixtures.seed(orders, catalog, jdbc);
        jdbc.update("update order_status_history set created_at='2023-12-31 23:59+07' where order_id=?",
                fixture.januaryOrder());
        jdbc.update("update order_status_history set created_at='2024-02-29 23:59+07' where order_id=?",
                fixture.februaryOrder());
        String query = "?from=2023-12-31&to=2024-02-29&groupBy=";
        report(query + "MONTH").andExpect(jsonPath("$.buckets.length()").value(3))
                .andExpect(jsonPath("$.buckets[0].periodStart").value("2023-12-01"))
                .andExpect(jsonPath("$.buckets[1].deliveredOrders").value(0))
                .andExpect(jsonPath("$.buckets[2].revenueUsd").value(8.00))
                .andExpect(jsonPath("$.revenueUsd").value(20.50));
        report(query + "DAY").andExpect(jsonPath("$.buckets.length()").value(61))
                .andExpect(jsonPath("$.buckets[60].periodStart").value("2024-02-29"))
                .andExpect(jsonPath("$.buckets[60].revenueUsd").value(8.00))
                .andExpect(jsonPath("$.revenueUsd").value(20.50));
    }

    @ParameterizedTest
    @ValueSource(strings = {"STAFF", "CUSTOMER"})
    void sales_unauthorizedRole_returns403(String role) throws Exception {
        mockMvc.perform(get(URL + DAILY).with(TestAuth.asRole(1L, role))).andExpect(status().isForbidden());
    }

    @Test
    void sales_anonymous_returns401() throws Exception {
        mockMvc.perform(get(URL + DAILY)).andExpect(status().isUnauthorized());
    }

    @ParameterizedTest
    @CsvSource({
            "from=2024-01-31&to=2024-02-01, VALIDATION_FAILED",
            "from=2024-01-31&groupBy=DAY, VALIDATION_FAILED",
            "to=2024-02-01&groupBy=DAY, VALIDATION_FAILED",
            "from=2024-01-31&to=2024-02-01&groupBy=WEEK, MALFORMED_REQUEST",
            "from=2024-02-30&to=2024-03-01&groupBy=DAY, MALFORMED_REQUEST",
            "from=2024-02-01&to=2024-01-31&groupBy=DAY, BAD_REQUEST",
            "from=2024-01-01&to=2025-01-01&groupBy=MONTH, BAD_REQUEST"
    })
    void sales_invalidInput_returnsContractError(String query, String code) throws Exception {
        mockMvc.perform(get(URL + "?" + query).with(TestAuth.asRole(1L, "ADMIN")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(code));
    }

    private ResultActions report(String query) throws Exception {
        return mockMvc.perform(get(URL + query).with(TestAuth.asRole(1L, "MANAGER")))
                .andExpect(status().isOk());
    }
}
