package com.psar.messaging.jobs;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.psar.messaging.event.EventEnvelope;
import com.psar.messaging.event.Route;
import com.psar.notification.service.TelegramSender;
import lombok.RequiredArgsConstructor;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;

import java.io.IOException;

import static com.psar.messaging.event.Route.*;

@QueuedJobs
@RequiredArgsConstructor
public class JobListeners {
    private final JobWorker worker;
    private final TelegramSender telegram;
    private final ObjectMapper mapper;

    @RabbitListener(queues = {"q.maintenance", "q.payment.process", "q.subscription", "q.reminder", "q.telegram"})
    public void receive(Message message) throws IOException {
        var properties = message.getMessageProperties();
        var event = mapper.readValue(message.getBody(), EventEnvelope.class);
        Route route = Route.forKey(event.routingKey());
        String expected = switch (route) {
            case ORDER_EXPIRY, LOYALTY_EXPIRY, TOKEN_CLEANUP, PROMOTION_SCAN -> "q.maintenance";
            case PAYMENT_CHECK -> "q.payment.process";
            case SUBSCRIPTION_EXPIRY, SUBSCRIPTION_UNPAID -> "q.subscription";
            case CART_SCAN, STOCK_SCAN, DELIVERY_SCAN, SUMMARY -> "q.reminder";
            case TELEGRAM_SEND -> "q.telegram";
            default -> throw new IllegalArgumentException("Unsupported job");
        };
        if (!event.routingKey().equals(properties.getReceivedRoutingKey())
                || !expected.equals(properties.getConsumerQueue())) {
            throw new IllegalArgumentException("Mismatched job binding");
        }
        if (route == TELEGRAM_SEND) telegram.send(event.aggregateId());
        else worker.handle(event);
    }
}
