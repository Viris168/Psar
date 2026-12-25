package com.psar.messaging;

import com.psar.messaging.event.DomainEvent;
import com.psar.messaging.event.EventEnvelope;
import com.psar.messaging.event.Route;
import com.psar.messaging.outbox.OutboxPublisher;
import com.psar.support.IntegrationTest;
import com.psar.support.MessagingFixtures;
import com.psar.support.RabbitTestConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;

@Import(RabbitTestConfiguration.class)
class MessagingBrokerTest extends IntegrationTest {
    @Autowired AmqpAdmin admin;
    @Autowired RabbitTemplate rabbit;
    @Autowired OutboxPublisher publisher;
    @Autowired TransactionTemplate tx;
    @Autowired JdbcTemplate jdbc;

    /** A fixture sends the stored envelope. Automatic relay and application bindings belong to M1. */
    @Test
    void envelope_isolatedQueue_roundTripsTypedReference() throws Exception {
        var event = new DomainEvent(Route.ORDER_STATUS_CHANGED, new DomainEvent.History(35));
        var committed = tx.execute(status -> publisher.publish(event));
        var captured = new MessagingFixtures(jdbc, objectMapper).capture(committed.eventId());
        String queue = admin.declareQueue().getName();
        try {
            rabbit.convertAndSend("", queue, objectMapper.writeValueAsBytes(captured));
            var received = rabbit.receive(queue, 5000);
            assertThat(received).isNotNull();
            var decoded = objectMapper.readValue(received.getBody(), EventEnvelope.class);
            assertThat(decoded.eventId()).isEqualTo(committed.eventId());
            assertThat(decoded.event(objectMapper)).isEqualTo(event);
        } finally {
            admin.deleteQueue(queue);
        }
    }
}
