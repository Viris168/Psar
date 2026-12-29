package com.psar.ai;

import com.psar.ai.service.tool.Actor;
import com.psar.ai.service.tool.CatalogSearch;
import com.psar.support.CatalogFixtures;
import com.psar.support.IntegrationTest;
import com.psar.support.SystemFixtures;
import com.psar.user.entity.Role;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;

@Transactional
class CatalogSearchIntegrationTest extends IntegrationTest {
    @Autowired CatalogSearch search;
    @Autowired CatalogFixtures catalog;
    @Autowired SystemFixtures users;
    @Autowired JdbcTemplate jdbc;
    @Autowired EntityManager entities;

    @Test
    void publicLookupReflectsCurrentStoreVisibilityAndNeverShowsCost() {
        var actor = new Actor(users.user(Role.CUSTOMER).getId(),Actor.Role.CUSTOMER);
        var product = catalog.product(catalog.category("Grains"),"Sticky Rice","4.20",17,1);
        // The fixture increments stock with a bulk update, bypassing the managed entity.
        entities.refresh(product);
        assertThat(product.getQuantity()).isEqualTo(17);
        assertThat(search.answer(actor,product.getSku(),"en"))
                .contains("Sticky Rice","$4.20","in stock").doesNotContain("2.10","17");
        jdbc.update("update products set is_active=false where id=?",product.getId());
        assertThat(search.answer(actor,product.getSku(),"en")).isEqualTo("No matching products found.");
    }
}
