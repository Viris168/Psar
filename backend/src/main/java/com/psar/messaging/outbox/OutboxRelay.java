package com.psar.messaging.outbox;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.psar.messaging.config.RabbitConfig;
import com.psar.messaging.event.EventEnvelope;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.concurrent.TimeUnit;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.messaging", name = "enabled", havingValue = "true")
public class OutboxRelay {
    private final RelayStore store;
    private final RabbitTemplate rabbit;
    private final ObjectMapper mapper;
    private final MeterRegistry metrics;

    @Scheduled(fixedDelay = 5000)
    @SchedulerLock(name = "OutboxRelay", lockAtMostFor = "PT3M")
    @Transactional(propagation = Propagation.NEVER)
    public void run() {
        // Claim one row at a time so slow confirmations cannot expire the rest of the batch.
        for (int i = 0; i < 20; i++) {
            var due = store.claim();
            if (due.isEmpty()) {
                return;
            }
            var claim = due.get();
            String error;
            try {
                error = publish(claim);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return; // another worker will recover the lease
            } catch (Exception ex) {
                error = ex.getClass().getSimpleName();
            }
            boolean exhausted = claim.attempts() + 1 >= 12;
            if (!store.finish(claim, error, exhausted)) {
                log.warn("Lease replaced while publishing event {}", claim.id());
            } else if (error != null) {
                metrics.counter("psar.outbox.publish.errors").increment();
                if (exhausted) {
                    log.error("Outbox event {} FAILED after 12 attempts ({})", claim.id(), error);
                } else {
                    log.warn("Outbox event {} deferred ({})", claim.id(), error);
                }
                return;
            }
        }
    }

    private String publish(RelayStore.Claim claim) throws Exception {
        var envelope = new EventEnvelope(claim.id(), claim.type(), claim.version(), claim.aggregate(),
                claim.reference(), claim.created().toInstant(), mapper.readTree(claim.payload()));
        var message = MessageBuilder.withBody(mapper.writeValueAsBytes(envelope))
                .setContentType("application/json").setMessageId(claim.id().toString())
                .setDeliveryMode(MessageDeliveryMode.PERSISTENT).build();
        // Correlation belongs to the individual attempt, messageId belongs to the business event.
        var correlation = new CorrelationData(claim.token().toString());
        rabbit.send(RabbitConfig.EVENTS, claim.type(), message, correlation);
        var confirm = correlation.getFuture().get(5, TimeUnit.SECONDS);
        if (correlation.getReturned() != null) {
            return "UNROUTABLE";
        }
        return confirm.isAck() ? null : "NACK";
    }
}
