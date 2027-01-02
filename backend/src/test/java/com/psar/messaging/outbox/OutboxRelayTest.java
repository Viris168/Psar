package com.psar.messaging.outbox;

import com.psar.messaging.config.RabbitConfig;
import com.psar.messaging.event.DomainEvent;
import com.psar.messaging.event.EventEnvelope;
import com.psar.messaging.event.Route;
import com.psar.support.IntegrationTest;
import com.psar.support.RabbitTestConfiguration;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.RabbitMQContainer;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@Import({RabbitTestConfiguration.class, OutboxRelayTest.Listeners.class})
@TestPropertySource(properties = {"app.messaging.enabled=true", "app.ai.memory.listener-enabled=false", "spring.rabbitmq.listener.simple.retry.initial-interval=20ms"})
class OutboxRelayTest extends IntegrationTest {
    @Autowired RabbitMQContainer broker;
    @Autowired JdbcTemplate jdbc;
    @Autowired OutboxPublisher publisher;
    @Autowired TransactionTemplate tx;
    @Autowired RelayStore store;
    @Autowired OutboxRelay relay;
    @Autowired RabbitTemplate rabbit;
    @Autowired MeterRegistry metrics;
    @Autowired MessageProcessor processor;
    @Autowired AmqpAdmin admin;
    @Autowired FailingHandler handler;

    @TestConfiguration(proxyBeanMethods = false)
    static class Listeners {
        @Bean FailingHandler handler(MessageProcessor processor) {
            return new FailingHandler(processor);
        }
    }

    static class FailingHandler {
        private final MessageProcessor processor;
        final AtomicInteger attempts = new AtomicInteger();
        final AtomicInteger applied = new AtomicInteger();
        final AtomicInteger received = new AtomicInteger();
        volatile boolean fail = true;

        FailingHandler(MessageProcessor processor) {
            this.processor = processor;
        }

        @RabbitListener(queues = "q.telegram")
        public void consume(Message message) {
            var id = UUID.fromString(message.getMessageProperties().getMessageId());
            processor.processOnce("test-recipient", id, () -> {
                attempts.incrementAndGet();
                if (fail) {
                    throw new IllegalStateException("test failure");
                }
                applied.incrementAndGet();
            });
            received.incrementAndGet();
        }
    }

    private EventEnvelope enqueue() {
        return tx.execute(s -> publisher.publish(new DomainEvent(Route.ORDER_CREATED, new DomainEvent.Order(9))));
    }

    private String state(EventEnvelope event) {
        return jdbc.queryForObject("select status from outbox_events where id=?", String.class, event.eventId());
    }

    private void verifyDelivered(EventEnvelope event) throws IOException {
        assertThat(state(event)).isEqualTo("SENT");
        var message = rabbit.receive("q.notification", 5000);
        assertThat(message).isNotNull();
        assertThat(message.getMessageProperties().getReceivedDeliveryMode()).isEqualTo(MessageDeliveryMode.PERSISTENT);
        assertThat(objectMapper.readValue(message.getBody(), EventEnvelope.class).eventId()).isEqualTo(event.eventId());
    }

    @Test
    void routing_eachKey_reachesItsQueue() {
        var keys = Arrays.stream(Route.values()).map(Route::key).toList();
        assertThat(keys).doesNotHaveDuplicates();
        for (Route route : Route.values()) {
            String queue = RabbitConfig.queueFor(route);
            assertThat(admin.getQueueInfo(queue)).isNotNull();
            // Exercise the actual bindings without dispatching a synthetic message to the test listener.
            if (route == Route.TELEGRAM_SEND) {
                continue;
            }
            rabbit.convertAndSend(RabbitConfig.EVENTS, route.key(), "binding-test");
            var message = rabbit.receive(queue, 5000);
            assertThat(message).isNotNull();
            assertThat(message.getMessageProperties().getReceivedRoutingKey()).isEqualTo(route.key());
        }
    }

    @Test
    void consume_twoQueues_bothRun() throws Exception {
        String audit = admin.declareQueue().getName();
        var event = enqueue();
        try {
            admin.declareBinding(new Binding(audit, Binding.DestinationType.QUEUE,
                    RabbitConfig.EVENTS, event.routingKey(), Map.of()));
            relay.run();
            var effects = new AtomicInteger();
            for (String queue : List.of("q.notification", audit)) {
                var received = rabbit.receive(queue, 5000);
                assertThat(received).isNotNull();
                var envelope = objectMapper.readValue(received.getBody(), EventEnvelope.class);
                assertThat(envelope.eventId()).isEqualTo(event.eventId());
                assertThat(processor.processOnce(queue, envelope.eventId(), effects::incrementAndGet)).isTrue();
                assertThat(processor.processOnce(queue, envelope.eventId(), effects::incrementAndGet)).isFalse();
            }
            assertThat(effects).hasValue(2);
        } finally {
            admin.deleteQueue(audit);
        }
    }

    @Test
    void relay_rolledBackTransaction_nothingPublished() {
        tx.executeWithoutResult(s -> {
            enqueue();
            s.setRollbackOnly();
        });
        relay.run();
        assertThat(rabbit.receive("q.notification", 100)).isNull();
    }

    @Test
    void relay_workerDies_leaseRecoveredAndStaleCompletionIgnored() throws Exception {
        var event = enqueue();
        var stale = store.claim().orElseThrow();
        assertThat(store.claim()).isEmpty();
        clock.advance(Duration.ofMinutes(2));
        var current = store.claim().orElseThrow();
        assertThat(current.id()).isEqualTo(stale.id());
        assertThat(store.finish(stale, null, false)).isFalse();
        clock.advance(Duration.ofMinutes(2));
        relay.run();
        verifyDelivered(event);
    }

    @Test
    void relay_unroutable_neverSentUntilBindingRestored() throws Exception {
        var event = enqueue();
        var binding = new Binding("q.notification", Binding.DestinationType.QUEUE,
                RabbitConfig.EVENTS, event.routingKey(), Map.of());
        admin.removeBinding(binding);
        try {
            relay.run();
            assertThat(state(event)).isEqualTo("PENDING");
            assertThat(jdbc.queryForObject("select last_error from outbox_events where id=?", String.class,
                    event.eventId())).isEqualTo("UNROUTABLE");
        } finally {
            admin.declareBinding(binding);
        }
        clock.advance(Duration.ofSeconds(6));
        relay.run();
        verifyDelivered(event);
    }

    @Test
    void relay_confirmedMessageSurvivesBrokerRestartWithoutRepublishing() throws Exception {
        var event = enqueue();
        relay.run();
        assertThat(state(event)).isEqualTo("SENT");
        await().atMost(Duration.ofSeconds(5))
                .until(() -> admin.getQueueInfo("q.notification").getMessageCount() == 1);

        // Restart only this test's disposable broker. Do not run the relay again.
        try {
            assertThat(broker.execInContainer("rabbitmqctl", "stop_app").getExitCode()).isZero();
        } finally {
            assertThat(broker.execInContainer("rabbitmqctl", "start_app").getExitCode()).isZero();
        }
        await().atMost(Duration.ofSeconds(15)).ignoreExceptions()
                .until(() -> admin.getQueueInfo("q.notification") != null);
        verifyDelivered(event);
        assertThat(rabbit.receive("q.notification", 250)).isNull();
    }

    @Test
    void relay_brokerDown_pendingThenSent() throws Exception {
        var event = enqueue();
        try {
            assertThat(broker.execInContainer("rabbitmqctl", "stop_app").getExitCode()).isZero();
            relay.run();
            assertThat(state(event)).isEqualTo("PENDING");
            assertThat(store.claim()).isEmpty();
        } finally {
            assertThat(broker.execInContainer("rabbitmqctl", "start_app").getExitCode()).isZero();
        }
        await().atMost(Duration.ofSeconds(15)).ignoreExceptions()
                .until(() -> admin.getQueueInfo("q.notification") != null);
        clock.advance(Duration.ofSeconds(6));
        relay.run();
        verifyDelivered(event);
    }

    @Test
    void relay_confirmTimeout_retriesSameId() throws Exception {
        var event = enqueue();
        var delayed = mock(RabbitTemplate.class);
        doAnswer(call -> {
            CorrelationData data = call.getArgument(3);
            data.getFuture().completeExceptionally(new TimeoutException());
            return null;
        }).when(delayed).send(anyString(), anyString(), any(Message.class), any(CorrelationData.class));
        new OutboxRelay(store, delayed, objectMapper, metrics).run();
        assertThat(state(event)).isEqualTo("PENDING");
        clock.advance(Duration.ofSeconds(6));
        relay.run();
        verifyDelivered(event);
    }

    @Test
    void relay_lastAttemptNegativeAck_failedAndRetained() {
        var event = enqueue();
        jdbc.update("update outbox_events set attempts=11 where id=?", event.eventId());
        var negative = mock(RabbitTemplate.class);
        doAnswer(call -> {
            CorrelationData data = call.getArgument(3);
            data.getFuture().complete(new CorrelationData.Confirm(false, "test"));
            return null;
        }).when(negative).send(anyString(), anyString(), any(Message.class), any(CorrelationData.class));
        new OutboxRelay(store, negative, objectMapper, metrics).run();
        assertThat(state(event)).isEqualTo("FAILED");
        assertThat(store.claim()).isEmpty();
    }

    @Test
    void consume_poisonMessage_fourAttemptsThenDeadLetterAndIdempotentReplay() throws Exception {
        var event = tx.execute(s -> publisher.publish(
                new DomainEvent(Route.TELEGRAM_SEND, new DomainEvent.Delivery(31))));
        relay.run();
        Message dead = rabbit.receive(RabbitConfig.DEAD_QUEUE, 10000);
        assertThat(dead).isNotNull();
        assertThat(handler.attempts).hasValue(4);
        assertThat(dead.getMessageProperties().getReceivedRoutingKey()).isEqualTo(event.routingKey());
        assertThat(objectMapper.readValue(dead.getBody(), EventEnvelope.class).eventId()).isEqualTo(event.eventId());
        handler.fail = false;
        for (int i = 0; i < 2; i++) {
            Message replay = org.springframework.amqp.core.MessageBuilder.withBody(dead.getBody())
                    .setMessageId(event.eventId().toString()).build();
            rabbit.send(RabbitConfig.EVENTS, event.routingKey(), replay);
        }
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(handler.received).hasValue(2));
        assertThat(handler.applied).hasValue(1);
    }
}
