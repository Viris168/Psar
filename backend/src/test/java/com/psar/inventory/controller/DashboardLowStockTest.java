package com.psar.inventory.controller;

import com.psar.support.CatalogFixtures;
import com.psar.support.IntegrationTest;
import com.psar.support.OrderFixtures;
import com.psar.support.ReportFixtures;
import com.psar.support.TestAuth;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Transactional
class DashboardLowStockTest extends IntegrationTest {
    private static final String URL = "/api/admin/inventory/low-stock";

    @Autowired CatalogFixtures catalog;
    @Autowired OrderFixtures orders;
    @Autowired JdbcTemplate jdbc;

    @Test
    void lowStock_sharedFixture_onlyActiveAtOrBelowMinimumUntilReplenished() throws Exception {
        // Isolate the global list from earlier tests for this transaction only.
        jdbc.update("update products set is_active=false where is_active and quantity <= min_stock");
        var fixture = ReportFixtures.seed(orders, catalog, jdbc);
        var atMinimum = jdbc.queryForMap("""
                select p.public_id, p.sku from products p join order_items i on p.id=i.product_id
                where i.order_id=? and i.product_name='A'
                """, fixture.januaryOrder());
        var below = catalog.product(catalog.category("Low"), "Below", "2.00", 1, 2);
        var manager = catalog.manager();

        mockMvc.perform(get(URL + "?size=1").with(TestAuth.asRole(1L, "ADMIN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].publicId").value(below.getPublicId().toString()));
        mockMvc.perform(get(URL + "?size=1&page=1").with(TestAuth.as(manager)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].name").value("A"))
                .andExpect(jsonPath("$.content[0].publicId").value(atMinimum.get("public_id").toString()))
                .andExpect(jsonPath("$.content[0].sku").value(atMinimum.get("sku")))
                .andExpect(jsonPath("$.content[0].quantity").value(2))
                .andExpect(jsonPath("$.content[0].minStock").value(2))
                .andExpect(jsonPath("$.content[0].id").doesNotExist());

        mockMvc.perform(post("/api/admin/inventory/adjustments").with(TestAuth.as(manager))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("productPublicId", atMinimum.get("public_id"),
                                "change", 1, "reason", "CORRECTION"))))
                .andExpect(status().isCreated());
        mockMvc.perform(get(URL).with(TestAuth.as(manager)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].publicId").value(below.getPublicId().toString()));
    }

    @Test
    void lowStock_unauthorized_deniesAccess() throws Exception {
        mockMvc.perform(get(URL)).andExpect(status().isUnauthorized());
        for (String role : List.of("STAFF", "CUSTOMER")) {
            mockMvc.perform(get(URL).with(TestAuth.asRole(1L, role))).andExpect(status().isForbidden());
        }
    }
}
