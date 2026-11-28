package com.psar.loyalty.controller;

import com.psar.catalog.entity.Product;
import com.psar.loyalty.entity.PointTransaction;
import com.psar.loyalty.entity.PointTransactionType;
import com.psar.notification.entity.Notification;
import com.psar.notification.entity.NotificationType;
import com.psar.order.entity.Order;
import com.psar.order.entity.OrderStatus;
import com.psar.order.entity.PaymentMethod;
import com.psar.order.repository.OrderRepository;
import com.psar.payment.entity.Payment;
import com.psar.payment.entity.PaymentStatus;
import com.psar.payment.repository.PaymentRepository;
import com.psar.support.CatalogFixtures;
import com.psar.support.IntegrationTest;
import com.psar.support.LoyaltyFixtures;
import com.psar.support.OrderFixtures;
import com.psar.support.PaymentFixtures;
import com.psar.support.SystemFixtures;
import com.psar.support.TestAuth;
import com.psar.user.entity.Role;
import com.psar.user.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Points through the real order flow: DELIVERED earns (and notifies), REFUNDED takes them back. */
class PointsWorkflowTest extends IntegrationTest {

    @Autowired
    private CatalogFixtures fixtures;

    @Autowired
    private OrderFixtures orders;

    @Autowired
    private PaymentFixtures payments;

    @Autowired
    private SystemFixtures system;

    @Autowired
    private LoyaltyFixtures loyalty;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private PaymentRepository paymentRepository;

    private User staff;
    private User manager;
    private User customer;
    private Product tv;

    @BeforeEach
    void setUp() {
        staff = system.user(Role.STAFF);
        manager = system.user(Role.MANAGER);
        customer = orders.customer();
        tv = fixtures.product(fixtures.category("Points flow " + System.nanoTime()), "Radio", "120.00", 10, 0);
    }

    @Test
    void deliver_pointsEarnedAndNotified() throws Exception {
        Order order = khqr(OrderStatus.OUT_FOR_DELIVERY);

        deliver(order).andExpect(status().isOk());

        // $121.00 total − $1.00 delivery = $120.00 > $100 → 5 points
        assertThat(orderRepository.findById(order.getId()).orElseThrow().getPointsEarned()).isEqualTo(5);
        assertThat(loyalty.balance(customer)).isEqualTo(5);
        assertThat(loyalty.ledgerSum(customer)).isEqualTo(5);
        List<Notification> sent = system.notifications(customer, NotificationType.POINTS_EARNED);
        assertThat(sent).hasSize(1);
        assertThat(sent.getFirst().getTitle()).isEqualTo("You earned 5 points");
        assertThat(sent.getFirst().getMessage()).contains(order.getOrderNo());
    }

    @Test
    void deliver_belowEveryRule_noPointsNoNotification() throws Exception {
        Product cheap = fixtures.product(fixtures.category("Points cheap " + System.nanoTime()), "Soap", "50.00",
                10, 0);
        Order order = orders.order(customer, orders.cityAddress(customer), PaymentMethod.KHQR,
                OrderStatus.OUT_FOR_DELIVERY, Map.of(cheap, 1));
        markPaid(order);

        deliver(order).andExpect(status().isOk());

        assertThat(orderRepository.findById(order.getId()).orElseThrow().getPointsEarned()).isZero();
        assertThat(loyalty.transactions(customer)).isEmpty();
        assertThat(system.notifications(customer, NotificationType.POINTS_EARNED)).isEmpty();
    }

    @Test
    void refundDelivered_pointsReversed() throws Exception {
        Order order = khqr(OrderStatus.OUT_FOR_DELIVERY);
        deliver(order).andExpect(status().isOk());
        assertThat(loyalty.balance(customer)).isEqualTo(5);

        mockMvc.perform(post("/api/admin/orders/" + order.getPublicId() + "/refund").with(TestAuth.as(manager))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("reason", "Broken on arrival", "restock", false))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUNDED"));

        assertThat(loyalty.balance(customer)).isZero();
        assertThat(loyalty.ledgerSum(customer)).isZero();
        PointTransaction refund = loyalty.transactions(customer).getFirst();
        assertThat(refund.getType()).isEqualTo(PointTransactionType.REFUND);
        assertThat(refund.getPoints()).isEqualTo(-5);
        assertThat(refund.getOrderId()).isEqualTo(order.getId());
    }

    private Order khqr(OrderStatus status) {
        Order order = orders.order(customer, orders.cityAddress(customer), PaymentMethod.KHQR, status,
                Map.of(tv, 1));
        markPaid(order);
        return order;
    }

    private void markPaid(Order order) {
        Payment payment = payments.payment(order);
        payment.setStatus(PaymentStatus.SUCCESS);
        payment.setTransactionRef("TX-" + UUID.randomUUID());
        payment.setPaidAt(clock.instant());
        paymentRepository.save(payment);
    }

    private ResultActions deliver(Order order) throws Exception {
        return mockMvc.perform(patch("/api/admin/orders/" + order.getPublicId() + "/status")
                .with(TestAuth.as(staff)).contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("status", "DELIVERED"))));
    }
}
