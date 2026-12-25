package com.psar.messaging;

import com.psar.messaging.event.DomainEvent;
import com.psar.messaging.event.EventEnvelope;
import com.psar.messaging.event.Route;
import com.psar.messaging.outbox.JobDispatcher;
import com.psar.messaging.outbox.MessageProcessor;
import com.psar.messaging.outbox.OutboxPublisher;
import com.psar.notification.service.NotificationDeliveryService;
import com.psar.support.IntegrationTest;
import com.psar.support.MessagingFixtures;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.*;

class MessagingContractTest extends IntegrationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired OutboxPublisher publisher;
    @Autowired MessageProcessor processor;
    @Autowired JobDispatcher jobs;
    @Autowired NotificationDeliveryService deliveries;

    private final DomainEvent event = new DomainEvent(Route.ORDER_CREATED, new DomainEvent.Order(17));

    @Test
    void publish_commit_roundTripsPendingEventAndDeduplicatesPerConsumer() {
        EventEnvelope saved = tx.execute(status -> publisher.publish(event));
        var fixtures = new MessagingFixtures(jdbc, objectMapper);
        EventEnvelope captured = fixtures.capture(saved.eventId());
        assertThat(captured.event(objectMapper)).isEqualTo(event);
        assertThat(captured.occurredAt()).isEqualTo(saved.occurredAt());
        assertThat(jdbc.queryForObject("select status from outbox_events where id=?", String.class,
                saved.eventId())).isEqualTo("PENDING");
        var calls = new AtomicInteger();
        fixtures.deliverTwice(saved.eventId(), e -> processor.processOnce("orders", e.eventId(), calls::incrementAndGet));
        assertThat(calls).hasValue(1);
        assertThat(processor.processOnce("audit", saved.eventId(), calls::incrementAndGet)).isTrue();
        assertThat(calls).hasValue(2);
    }

    @Test
    void publish_noTransactionOrRollback_noPendingRow() {
        assertThatThrownBy(() -> publisher.publish(event)).isInstanceOf(IllegalTransactionStateException.class);
        UUID id = tx.execute(status -> {
            UUID published = publisher.publish(event).eventId();
            status.setRollbackOnly();
            return published;
        });
        assertThat(jdbc.queryForObject("select count(*) from outbox_events where id=?", Integer.class, id)).isZero();
    }

    @Test
    void processOnce_simultaneousDelivery_oneWinner() throws Exception {
        var start = new CyclicBarrier(2);
        var id = UUID.randomUUID();
        var calls = new AtomicInteger();
        try (var pool = Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<Boolean> attempt = () -> {
                start.await(5, TimeUnit.SECONDS);
                return processor.processOnce("same-worker", id, calls::incrementAndGet);
            };
            var first = pool.submit(attempt);
            var second = pool.submit(attempt);
            assertThat(first.get(10, TimeUnit.SECONDS)).isNotEqualTo(second.get(10, TimeUnit.SECONDS));
            assertThat(calls).hasValue(1);
        }
    }

    @Test
    void processOnce_handlerFails_rollsBackClaimAndEffectThenAllowsRetry() {
        UUID id = UUID.randomUUID();
        Runnable effect = () -> jdbc.update("insert into job_occurrences (job_name,target_id,occurrence_key,scheduled_at) "
                + "values ('test',0,?,now())", id.toString());
        assertThatThrownBy(() -> processor.processOnce("worker", id, () -> {
            effect.run();
            throw new IllegalStateException("rollback");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(processor.processOnce("worker", id, effect)).isTrue();
        assertThat(processor.processOnce("worker", id, effect)).isFalse();
    }

    @Test
    void enqueue_sameOccurrence_oneRequest() {
        String occurrence = UUID.randomUUID().toString();
        assertThat(jobs.enqueue(Route.SUMMARY, 0, occurrence, clock.instant())).isTrue();
        assertThat(jobs.enqueue(Route.SUMMARY, 0, occurrence, clock.instant())).isFalse();
        assertThat(jdbc.queryForObject("""
                select count(*) from outbox_events e join job_occurrences j on j.id=e.aggregate_id
                where j.occurrence_key=? and e.event_type=j.job_name
                """, Integer.class, occurrence)).isOne();
    }

    @Test
    void requestTelegram_sameRecipientAndKey_oneDeliveryWithoutNetwork() {
        tx.executeWithoutResult(status -> {
            Long user = jdbc.queryForObject("""
                    insert into users(email,password_hash,role) values (?, 'test', 'ADMIN') returning id
                    """, Long.class, UUID.randomUUID() + "@psar.test");
            Long notification = jdbc.queryForObject("""
                    insert into notifications(user_id,type,title,message) values (?,'DAILY_SUMMARY','title','body')
                    returning id
                    """, Long.class, user);
            assertThat(deliveries.requestTelegram(notification, "summary:today")).isTrue();
            assertThat(deliveries.requestTelegram(notification, "summary:today")).isFalse();
            Long deliveryId = jdbc.queryForObject("""
                    select d.id from notification_deliveries d join outbox_events e on e.aggregate_id=d.id
                    where d.notification_id=? and e.event_type='telegram.send.requested'
                    """, Long.class, notification);
            var fake = new MessagingFixtures.FakeTelegramSender();
            fake.send(deliveryId);
            assertThat(fake.sent()).containsExactly(deliveryId);
            status.setRollbackOnly();
        });
    }

    @Test
    void envelope_unknownVersionRouteOrUnsafePayload_rejected() {
        var id = UUID.randomUUID();
        var payload = objectMapper.createObjectNode().put("id", 17);
        assertThatIllegalArgumentException().isThrownBy(() -> new EventEnvelope(id, "order.created", 2,
                "Order", 17, clock.instant(), payload));
        assertThatIllegalArgumentException().isThrownBy(() -> Route.forKey("unexpected"));
        assertThatIllegalArgumentException().isThrownBy(() -> new DomainEvent(Route.ORDER_PAID,
                new DomainEvent.Payment(17)));
        assertThatIllegalArgumentException().isThrownBy(() -> new EventEnvelope(id, "order.created", 1,
                "Order", 17, clock.instant(), payload.put("token", "not allowed")));
    }
}
