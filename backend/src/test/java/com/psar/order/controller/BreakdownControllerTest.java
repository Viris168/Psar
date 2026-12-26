package com.psar.order.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.psar.support.CatalogFixtures;
import com.psar.support.IntegrationTest;
import com.psar.support.OrderFixtures;
import com.psar.support.ReportFixtures;
import com.psar.support.TestAuth;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Transactional
class BreakdownControllerTest extends IntegrationTest {
    private static final String BASE = "/api/admin/reports/";
    private static final String DATES = "?from=2024-01-31&to=2024-02-01";
    private static final List<String> REPORTS = List.of("top-products", "by-province", "by-delivery-type");

    @Autowired OrderFixtures orders;
    @Autowired CatalogFixtures catalog;
    @Autowired JdbcTemplate jdbc;

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN", "MANAGER"})
    void reports_sharedFixture_matchDeliveredTotals(String role) throws Exception {
        var fixture = ReportFixtures.seed(orders, catalog, jdbc);
        jdbc.update("insert into order_status_history(order_id,status,created_at) values (?,'DELIVERED',?)",
                fixture.januaryOrder(), ReportFixtures.BOTH.endExclusive().minusHours(1));
        var first = page("top-products", role, 0, 2);
        var second = page("top-products", role, 1, 2);
        assertThat(first.path("name").asText()).isEqualTo("B");
        assertThat(first.path("unitsSold").asInt()).isEqualTo(3);
        assertThat(second.path("name").asText()).isEqualTo("A");
        assertThat(second.path("unitsSold").asInt()).isEqualTo(2);
        assertThat(page("by-province", role, 0, 1)).isEqualTo(objectMapper.readTree(
                "{\"province\":\"Phnom Penh\",\"deliveredOrders\":2}"));
        assertThat(page("by-delivery-type", role, 0, 1)).isEqualTo(objectMapper.readTree(
                "{\"deliveryType\":\"CITY\",\"deliveredOrders\":2}"));
        mockMvc.perform(get(BASE + "top-products" + DATES + "&page=2&size=1").with(TestAuth.asRole(1L, role)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content").isEmpty());
    }

    @Test
    void topProducts_freeUnitsAndDeactivation_preservesLatestSnapshotAndUuidOrder() throws Exception {
        var fixture = ReportFixtures.seed(orders, catalog, jdbc);
        jdbc.update("update order_items set product_name='New B', free_quantity=1 where order_id=?",
                fixture.februaryOrder());
        jdbc.update("update products set is_active=false, name='Changed' where id in " +
                "(select product_id from order_items where order_id=?)", fixture.februaryOrder());
        var ids = jdbc.queryForList("""
                select p.public_id::text from products p join order_items i on p.id=i.product_id
                where i.order_id=? order by p.public_id
                """, String.class, fixture.januaryOrder());
        var first = page("top-products", "ADMIN", 0, 2);
        var second = page("top-products", "ADMIN", 1, 2);
        assertThat(List.of(first.get("productId").asText(), second.get("productId").asText())).isEqualTo(ids);
        assertThat(List.of(first.get("name").asText(), second.get("name").asText()))
                .containsExactlyInAnyOrder("A", "New B");
        assertThat(first.get("unitsSold").asInt()).isEqualTo(2);
        assertThat(second.get("unitsSold").asInt()).isEqualTo(2);
        jdbc.update("update order_items set free_quantity=quantity where order_id=? and product_name='A'",
                fixture.januaryOrder());
        assertThat(page("top-products", "ADMIN", 0, 1).get("name").asText()).isEqualTo("New B");
    }

    @Test
    void reports_splitDestinations_eachPageCountsOneDeliveryInLabelOrder() throws Exception {
        var fixture = ReportFixtures.seed(orders, catalog, jdbc);
        jdbc.update("update orders set province='Kampot', delivery_type='PROVINCE' where id=?", fixture.februaryOrder());
        for (String report : List.of("by-province", "by-delivery-type")) {
            var first = page(report, "MANAGER", 0, 2);
            var second = page(report, "MANAGER", 1, 2);
            assertThat(first.get("deliveredOrders").asInt()).isOne();
            assertThat(second.get("deliveredOrders").asInt()).isOne();
            boolean province = report.equals("by-province");
            String key = province ? "province" : "deliveryType";
            assertThat(first.get(key).asText()).isEqualTo(province ? "Kampot" : "CITY");
            assertThat(second.get(key).asText()).isEqualTo(province ? "Phnom Penh" : "PROVINCE");
        }
    }

    @Test
    void reports_emptyRange_returnEmptyPagesAndCapSize() throws Exception {
        for (String report : REPORTS) {
            mockMvc.perform(get(BASE + report + DATES + "&size=200").with(TestAuth.asRole(1L, "ADMIN")))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.content").isEmpty())
                    .andExpect(jsonPath("$.size").value(100)).andExpect(jsonPath("$.totalElements").value(0))
                    .andExpect(jsonPath("$.totalPages").value(0));
        }
    }

    @Test
    void reports_unauthorized_rejectEveryRoute() throws Exception {
        for (String report : REPORTS) {
            String url = BASE + report + DATES;
            mockMvc.perform(get(url)).andExpect(status().isUnauthorized());
            for (String role : List.of("STAFF", "CUSTOMER")) {
                mockMvc.perform(get(url).with(TestAuth.asRole(1L, role))).andExpect(status().isForbidden());
            }
        }
    }

    @Test
    void reports_invalidDates_returnContractErrors() throws Exception {
        for (String report : REPORTS) {
            invalid(report, "?to=2024-01-01", "VALIDATION_FAILED");
            invalid(report, "?from=bad&to=2024-01-01", "MALFORMED_REQUEST");
            invalid(report, "?from=2024-02-01&to=2024-01-01", "BAD_REQUEST");
            invalid(report, "?from=2024-01-01&to=2025-01-01", "BAD_REQUEST");
        }
    }

    private void invalid(String report, String dates, String code) throws Exception {
        mockMvc.perform(get(BASE + report + dates).with(TestAuth.asRole(1L, "MANAGER")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(code));
    }

    private JsonNode page(String report, String role, int page, int total) throws Exception {
        var response = mockMvc.perform(get(BASE + report + DATES + "&size=1&page=" + page)
                        .with(TestAuth.asRole(1L, role)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.page").value(page))
                .andExpect(jsonPath("$.size").value(1)).andExpect(jsonPath("$.totalElements").value(total))
                .andExpect(jsonPath("$.totalPages").value(total)).andExpect(jsonPath("$.content.length()").value(1))
                .andReturn().getResponse();
        return objectMapper.readTree(response.getContentAsByteArray()).get("content").get(0);
    }
}
