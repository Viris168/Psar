package com.psar.order.controller;

import com.psar.catalog.entity.Category;
import com.psar.catalog.entity.Product;
import com.psar.order.entity.Order;
import com.psar.order.entity.OrderStatus;
import com.psar.order.entity.PaymentMethod;
import com.psar.order.repository.OrderRepository;
import com.psar.support.CatalogFixtures;
import com.psar.support.IntegrationTest;
import com.psar.support.OrderFixtures;
import com.psar.support.SystemFixtures;
import com.psar.support.TestAuth;
import com.psar.user.entity.Address;
import com.psar.user.entity.Role;
import com.psar.user.entity.User;
import com.psar.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Map;

import static org.hamcrest.Matchers.empty;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AdminDriverControllerTest extends IntegrationTest {

    private static final String URL = "/api/admin/drivers";

    @Autowired
    private CatalogFixtures fixtures;

    @Autowired
    private OrderFixtures orders;

    @Autowired
    private SystemFixtures system;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private UserRepository userRepository;

    private User customer;
    private Address cityAddress;
    private Product rice;

    @BeforeEach
    void setUp() {
        customer = orders.customer();
        cityAddress = orders.cityAddress(customer);
        Category category = fixtures.category("Drivers");
        rice = fixtures.product(category, "Rice 5kg", "6.00", 10, 0);
    }

    @Test
    void list_showsActiveDriversWithOrdersOutForDelivery() throws Exception {
        User busy = orders.driver();
        User idle = orders.driver();
        assign(order(OrderStatus.OUT_FOR_DELIVERY), busy);
        assign(order(OrderStatus.OUT_FOR_DELIVERY), busy);
        assign(order(OrderStatus.DELIVERED), busy);
        assign(order(OrderStatus.PROCESSING), idle);

        mockMvc.perform(get(URL).with(TestAuth.as(system.user(Role.STAFF))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.publicId == '%s')].ordersOutForDelivery", busy.getPublicId())
                        .value(2))
                .andExpect(jsonPath("$[?(@.publicId == '%s')].ordersOutForDelivery", idle.getPublicId())
                        .value(0))
                .andExpect(jsonPath("$[?(@.publicId == '%s')].fullName", busy.getPublicId()).isNotEmpty())
                .andExpect(jsonPath("$[0].id").doesNotExist())
                .andExpect(jsonPath("$[0].userId").doesNotExist());
    }

    @Test
    void list_leavesOutDisabledDriversAndOtherStaff() throws Exception {
        User disabled = orders.driver();
        disabled.setActive(false);
        userRepository.save(disabled);
        User staff = system.user(Role.STAFF);

        mockMvc.perform(get(URL).with(TestAuth.as(system.user(Role.MANAGER))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.publicId == '%s')]", disabled.getPublicId()).value(empty()))
                .andExpect(jsonPath("$[?(@.publicId == '%s')]", staff.getPublicId()).value(empty()));
    }

    @Test
    void list_asCustomer_returns403() throws Exception {
        mockMvc.perform(get(URL).with(TestAuth.as(customer)))
                .andExpect(status().isForbidden());
    }

    @Test
    void list_asAdmin_returnsAList() throws Exception {
        orders.driver();
        mockMvc.perform(get(URL).with(TestAuth.as(system.user(Role.ADMIN))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.ordersOutForDelivery >= 0)]").isNotEmpty());
    }

    private Order order(OrderStatus status) {
        return orders.order(customer, cityAddress, PaymentMethod.CASH_ON_DELIVERY, status, Map.of(rice, 1));
    }

    private void assign(Order order, User driver) {
        order.setAssignedStaffId(driver.getId());
        orderRepository.save(order);
    }
}
