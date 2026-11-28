package com.psar.loyalty.controller;

import com.psar.catalog.entity.Product;
import com.psar.loyalty.service.PointsLedger;
import com.psar.order.entity.Order;
import com.psar.order.entity.OrderStatus;
import com.psar.order.entity.PaymentMethod;
import com.psar.support.CatalogFixtures;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PointsControllerTest extends IntegrationTest {

    @Autowired
    private CatalogFixtures fixtures;

    @Autowired
    private OrderFixtures orders;

    @Autowired
    private SystemFixtures system;

    @Autowired
    private LoyaltyFixtures loyalty;

    @Autowired
    private PointsLedger ledger;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private User customer;

    @BeforeEach
    void setUp() {
        customer = orders.customer();
    }

    @Test
    void myPoints_balanceAndExpiringSoon() throws Exception {
        Instant now = clock.instant();
        Instant soon = now.plus(Duration.ofDays(10));
        loyalty.givePoints(customer, 3, soon);
        loyalty.givePoints(customer, 4, now.plus(Duration.ofDays(29)));
        loyalty.givePoints(customer, 50, now.plus(Duration.ofDays(31)));

        mockMvc.perform(get("/api/points").with(TestAuth.as(customer)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(57))
                .andExpect(jsonPath("$.expiringSoon").value(7))
                .andExpect(jsonPath("$.nextExpiryAt").exists())
                .andExpect(jsonPath("$.expiring.length()").value(2))
                .andExpect(jsonPath("$.expiring[0].points").value(3));
    }

    @Test
    void myTransactions_newestFirstWithOrderNumber() throws Exception {
        Product radio = fixtures.product(fixtures.category("My points " + System.nanoTime()), "Radio", "120.00", 5,
                0);
        Order order = orders.order(customer, orders.cityAddress(customer), PaymentMethod.CASH_ON_DELIVERY,
                OrderStatus.CONFIRMED, Map.of(radio, 1));
        new TransactionTemplate(transactionManager).executeWithoutResult(s -> ledger.earnForOrder(order.getId(),
                customer.getId(), new BigDecimal("120.00"), false, clock.instant()));
        clock.advance(Duration.ofMinutes(1));
        loyalty.givePoints(customer, 2);

        mockMvc.perform(get("/api/points/transactions").with(TestAuth.as(customer)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].type").value("ADJUST"))
                .andExpect(jsonPath("$.content[1].type").value("EARN"))
                .andExpect(jsonPath("$.content[1].points").value(5))
                .andExpect(jsonPath("$.content[1].orderNo").value(order.getOrderNo()))
                .andExpect(jsonPath("$.content[1].orderPublicId").value(order.getPublicId().toString()))
                .andExpect(content().string(not(containsString("orderId"))))
                .andExpect(content().string(not(containsString("\"id\""))));
    }

    @Test
    void myPoints_otherCustomersNotVisible() throws Exception {
        loyalty.givePoints(customer, 40);
        User other = orders.customer();

        mockMvc.perform(get("/api/points").with(TestAuth.as(other)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(0))
                .andExpect(jsonPath("$.expiringSoon").value(0));
        mockMvc.perform(get("/api/points/transactions").with(TestAuth.as(other)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void myPoints_staffOrAnonymous_denied() throws Exception {
        mockMvc.perform(get("/api/points").with(TestAuth.as(system.user(Role.ADMIN))))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/points")).andExpect(status().isUnauthorized());
    }
}
