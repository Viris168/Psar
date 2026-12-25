package com.psar.messaging.jobs;

import com.psar.messaging.event.EventEnvelope;
import com.psar.messaging.event.Route;
import com.psar.notification.entity.NotificationType;
import com.psar.notification.service.*;
import com.psar.order.entity.OrderStatus;
import com.psar.order.entity.PaymentMethod;
import com.psar.payment.entity.PaymentStatus;
import com.psar.payment.service.bakong.FakeBakongClient;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import com.psar.support.*;
import com.psar.user.entity.Role;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.time.*;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@Import(RabbitTestConfiguration.class)
@TestPropertySource(properties = {"app.messaging.enabled=true", "app.messaging.jobs-enabled=true",
        "spring.rabbitmq.listener.simple.auto-startup=false", "app.telegram.enabled=false"})
class QueuedJobTest extends IntegrationTest {
    @Autowired WorkSchedule schedule;
    @Autowired JobWorker worker;
    @Autowired JobListeners listeners;
    @Autowired JdbcTemplate jdbc;
    @Autowired OrderFixtures orders;
    @Autowired PaymentFixtures payments;
    @Autowired CatalogFixtures catalog;
    @Autowired SystemFixtures system;
    @Autowired JobReminders reminders;
    @Autowired TelegramSettings settings;
    @MockitoSpyBean FakeBakongClient gateway;

    @AfterEach
    void turnOffTelegram() {
        settings.setEnabled(false);
        settings.setVerifiedChats(Map.of());
    }

    private EventEnvelope event(Route route, long target) {
        UUID id = jdbc.queryForObject("""
                select e.id from outbox_events e join job_occurrences j on j.id=e.aggregate_id
                where e.event_type=? and j.target_id=? and e.event_type=j.job_name and j.completed_at is null
                """, UUID.class, route.key(), target);
        return new MessagingFixtures(jdbc, objectMapper).capture(id);
    }

    @Test
    void paymentScan_duplicateScansAndRedelivery_oneVerifiedCall() throws Exception {
        var product = catalog.product(catalog.category("Checks"), "Tea", "2", 20, 0);
        var order = payments.khqrOrder(Map.of(product, 1));
        payments.payAtBakong(order);
        clock.advance(Duration.ofMinutes(2));
        schedule.paymentScan();
        clock.advance(Duration.ofMinutes(1));
        schedule.paymentScan();
        var envelope = event(Route.PAYMENT_CHECK, payments.payment(order).getId());
        var message = new Message(objectMapper.writeValueAsBytes(envelope));
        message.getMessageProperties().setReceivedRoutingKey(envelope.routingKey());
        message.getMessageProperties().setConsumerQueue("q.payment.process");
        listeners.receive(message);
        listeners.receive(message);
        assertThat(payments.payment(order).getStatus()).isEqualTo(PaymentStatus.SUCCESS);
        assertThat(payments.payment(order).getCheckAttempts()).isOne();
        assertThat(jdbc.queryForObject("""
                select count(*) from job_occurrences where job_name='bakong.budget' and target_id=?
                """, Integer.class, envelope.aggregateId())).isOne();
        message.getMessageProperties().setConsumerQueue("q.reminder");
        assertThatIllegalArgumentException().isThrownBy(() -> listeners.receive(message));
    }

    @Test
    void verification_gatewayUnavailable_remainsPendingUntilNextScheduledCheck() {
        var product = catalog.product(catalog.category("Offline"), "Tea", "2", 20, 0);
        var order = payments.khqrOrder(Map.of(product, 1));
        var payment = payments.payment(order);
        doThrow(new org.springframework.web.client.HttpServerErrorException(
                org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE)).when(gateway).findPaid(payment.getProviderRef());
        clock.advance(Duration.ofMinutes(2));
        schedule.paymentScan();
        var check = event(Route.PAYMENT_CHECK, payment.getId());
        worker.handle(check);
        worker.handle(check);
        verify(gateway, times(1)).findPaid(payment.getProviderRef());
        assertThat(payments.payment(order).getStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(payments.payment(order).getCheckAttempts()).isOne();
    }

    @Test
    void expiry_orderPaidWhileQueued_keepsPayment() {
        var product = catalog.product(catalog.category("Paid"), "Tea", "2", 20, 0);
        var order = payments.khqrOrder(Map.of(product, 1));
        payments.payAtBakong(order);
        clock.advance(Duration.ofMinutes(16));
        schedule.scan();
        schedule.paymentScan();
        var expire = event(Route.ORDER_EXPIRY, order.getId());
        worker.handle(event(Route.PAYMENT_CHECK, payments.payment(order).getId()));
        worker.handle(expire);
        assertThat(jdbc.queryForObject("select status from orders where id=?", String.class, order.getId()))
                .isEqualTo("PAID");
    }

    @Test
    void schedule_idleCartOnlyOnceAndEditedCartSkipped() {
        var product = catalog.product(catalog.category("Cart"), "Tea", "2", 20, 0);
        var customer = orders.customer();
        var cart = orders.cart(customer, Map.of(product, 1));
        clock.advance(Duration.ofHours(26));
        schedule.scan();
        schedule.scan();
        var e = event(Route.CART_SCAN, cart.getId());
        worker.handle(e);
        worker.handle(e);
        reminders.cart(cart.getId());
        assertThat(system.notifications(customer, NotificationType.CART_ABANDONED)).hasSize(1);
        clock.advance(Duration.ofHours(1));
        schedule.scan();
        var next = event(Route.CART_SCAN, cart.getId());
        jdbc.update("update carts set last_activity_at=? where id=?", clock.instant().atOffset(ZoneOffset.UTC), cart.getId());
        worker.handle(next);
        assertThat(system.notifications(customer, NotificationType.CART_ABANDONED)).hasSize(1);
    }

    @Test
    void cleanup_validSessionPreserved() {
        var customer = orders.customer();
        jdbc.update("""
                insert into refresh_tokens(user_id,token,expires_at) values (?, ?, now()-interval '3 days'),
                (?, ?, now()+interval '5 days')
                """, customer.getId(), UUID.randomUUID().toString(), customer.getId(), UUID.randomUUID().toString());
        schedule.scan();
        worker.handle(event(Route.TOKEN_CLEANUP, customer.getId()));
        assertThat(jdbc.queryForObject("select expires_at > now() from refresh_tokens where user_id=?",
                Boolean.class, customer.getId())).isTrue();
    }

    @Test
    void overdue_staleDeliverySkipped() {
        var staff = system.user(Role.STAFF);
        var customer = orders.customer();
        var product = catalog.product(catalog.category("Overdue"), "Tea", "2", 20, 0);
        var order = orders.order(customer, orders.cityAddress(customer), PaymentMethod.CASH_ON_DELIVERY,
                OrderStatus.OUT_FOR_DELIVERY, Map.of(product, 1));
        clock.advance(Duration.ofHours(25));
        schedule.scan();
        jdbc.update("update orders set status='DELIVERED' where id=?", order.getId());
        worker.handle(event(Route.DELIVERY_SCAN, order.getId()));
        assertThat(system.notifications(staff, NotificationType.DELIVERY_OVERDUE)).isEmpty();
    }

    @Test
    void stock_twoScans_singleDailyNotification() {
        var manager = system.user(Role.MANAGER);
        var product = catalog.product(catalog.category("Stock"), "Tea", "2", 1, 10);
        reminders.stock(product.getId());
        reminders.stock(product.getId());
        assertThat(system.notifications(manager, NotificationType.LOW_STOCK)).hasSize(1);
    }

    @Test
    void summary_previousSlotAdminOnlyDisabledTelegram() {
        var admin = system.user(Role.ADMIN);
        var staff = system.user(Role.STAFF);
        var before = ZonedDateTime.of(2026, 4, 2, 20, 59, 0, 0, WorkSchedule.SHOP);
        Instant slot = WorkSchedule.latest(before, LocalTime.of(21, 0));
        assertThat(slot).isEqualTo(Instant.parse("2026-04-01T14:00:00Z"));
        reminders.summary(slot);
        reminders.summary(slot);
        assertThat(system.notifications(admin, NotificationType.DAILY_SUMMARY)).hasSize(1);
        assertThat(system.notifications(staff, NotificationType.DAILY_SUMMARY)).isEmpty();
        assertThat(jdbc.queryForObject("select count(*) from notification_deliveries where user_id=? and channel='TELEGRAM'",
                Integer.class, admin.getId())).isZero();
    }

    @Test
    void telegram_timeoutNoBlindResend() {
        var admin = system.user(Role.ADMIN);
        jdbc.update("insert into user_profiles(user_id,full_name,telegram_chat_id) values (?,'admin','123')", admin.getId());
        settings.setEnabled(true);
        settings.setBotToken("fake");
        settings.setVerifiedChats(Map.of(admin.getId(), "123"));
        reminders.summary(Instant.parse("2026-01-01T14:00:00Z"));
        var transport = mock(TelegramTransport.class);
        when(transport.send(eq("123"), anyString())).thenThrow(new IllegalStateException("timeout"));
        var sender = new TelegramDelivery(settings, transport, jdbc, clock);
        long id = jdbc.queryForObject("select id from notification_deliveries where user_id=? and channel='TELEGRAM'",
                Long.class, admin.getId());
        sender.send(id);
        sender.send(id);
        verify(transport, times(1)).send(eq("123"), anyString());
        assertThat(jdbc.queryForObject("select status from notification_deliveries where id=?", String.class, id))
                .isEqualTo("UNKNOWN");
        assertThat(system.notifications(admin, NotificationType.DAILY_SUMMARY)).hasSize(1);
    }
}
