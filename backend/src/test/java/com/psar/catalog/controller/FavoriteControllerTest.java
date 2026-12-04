package com.psar.catalog.controller;

import com.psar.catalog.entity.Category;
import com.psar.catalog.entity.Product;
import com.psar.catalog.repository.ProductRepository;
import com.psar.support.CatalogFixtures;
import com.psar.support.IntegrationTest;
import com.psar.support.OrderFixtures;
import com.psar.support.TestAuth;
import com.psar.user.entity.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class FavoriteControllerTest extends IntegrationTest {

    @Autowired
    private CatalogFixtures fixtures;

    @Autowired
    private OrderFixtures orders;

    @Autowired
    private ProductRepository productRepository;

    @Test
    void save_twoProducts_listedNewestFirstAndSavingAgainIsHarmless() throws Exception {
        Category category = fixtures.category("Favorites order");
        Product first = fixtures.product(category, "Rice", "7.50", 10, 0);
        Product second = fixtures.product(category, "Oil", "2.00", 0, 0);
        User customer = orders.customer();

        save(customer, first.getPublicId());
        save(customer, second.getPublicId());
        save(customer, first.getPublicId());

        mockMvc.perform(get("/api/favorites").with(TestAuth.as(customer)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].publicId").value(second.getPublicId().toString()))
                .andExpect(jsonPath("$[0].inStock").value(false))
                .andExpect(jsonPath("$[1].publicId").value(first.getPublicId().toString()));
    }

    @Test
    void remove_savedProduct_goneFromListAndRemovingAgainIsHarmless() throws Exception {
        Product product = fixtures.product(fixtures.category("Favorites remove"), "Soap", "0.80", 5, 0);
        User customer = orders.customer();
        save(customer, product.getPublicId());

        for (int i = 0; i < 2; i++) {
            mockMvc.perform(delete("/api/favorites/{id}", product.getPublicId()).with(TestAuth.as(customer)))
                    .andExpect(status().isNoContent());
        }
        mockMvc.perform(get("/api/favorites").with(TestAuth.as(customer)))
                .andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void list_productDeactivatedAfterSaving_leftOut() throws Exception {
        Product product = fixtures.product(fixtures.category("Favorites inactive"), "Old soap", "0.80", 5, 0);
        User customer = orders.customer();
        save(customer, product.getPublicId());

        Product reloaded = productRepository.findById(product.getId()).orElseThrow();
        reloaded.setActive(false);
        productRepository.save(reloaded);

        mockMvc.perform(get("/api/favorites").with(TestAuth.as(customer)))
                .andExpect(jsonPath("$").isEmpty());
        mockMvc.perform(put("/api/favorites/{id}", product.getPublicId()).with(TestAuth.as(customer)))
                .andExpect(status().isNotFound());
    }

    @Test
    void save_unknownProduct_returns404() throws Exception {
        mockMvc.perform(put("/api/favorites/{id}", UUID.randomUUID()).with(TestAuth.as(orders.customer())))
                .andExpect(status().isNotFound());
    }

    @Test
    void favorites_otherCustomer_seesOnlyTheirOwn() throws Exception {
        Product product = fixtures.product(fixtures.category("Favorites owner"), "Tea", "1.20", 5, 0);
        save(orders.customer(), product.getPublicId());

        mockMvc.perform(get("/api/favorites").with(TestAuth.as(orders.customer())))
                .andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void favorites_staffOrAnonymous_forbidden() throws Exception {
        mockMvc.perform(get("/api/favorites").with(TestAuth.as(fixtures.manager())))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/favorites")).andExpect(status().isUnauthorized());
    }

    private void save(User customer, UUID productPublicId) throws Exception {
        mockMvc.perform(put("/api/favorites/{id}", productPublicId).with(TestAuth.as(customer)))
                .andExpect(status().isNoContent());
    }
}
