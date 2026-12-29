package com.psar.messaging.config;

import com.psar.messaging.event.Route;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarable;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "app.messaging", name = "enabled", havingValue = "true")
public class RabbitConfig {
    public static final String EVENTS = "shop.events";
    public static final String DEAD_EXCHANGE = "shop.dlx";
    public static final String DEAD_QUEUE = "q.dead-letter";

    /** The exhaustive switch makes every new routing key a deliberate binding decision. */
    public static String queueFor(Route route) {
        return switch (route) {
            case ORDER_CREATED, ORDER_PAID, ORDER_STATUS_CHANGED, ORDER_TRACKING, ORDER_EXPIRED,
                 PAYMENT_LATE, POINTS_EARNED, STOCK_LOW, SUBSCRIPTION_ACTIVATED, SUBSCRIPTION_EXPIRING ->
                    "q.notification";
            case PROMOTION_LAUNCHED, PROMOTION_BATCH -> "q.promotion.broadcast";
            case PAYMENT_CHECK -> "q.payment.process";
            case SUBSCRIPTION_EXPIRY, SUBSCRIPTION_UNPAID -> "q.subscription";
            case ORDER_EXPIRY, PROMOTION_SCAN, LOYALTY_EXPIRY, TOKEN_CLEANUP -> "q.maintenance";
            case STOCK_SCAN, DELIVERY_SCAN, CART_SCAN, SUMMARY -> "q.reminder";
            case MEMORY_EXTRACT -> "q.ai.memory";
            case DOCUMENT_UPLOADED -> "q.ai.document";
            case TELEGRAM_SEND -> "q.telegram";
        };
    }

    @Bean
    Declarables shopTopology() {
        var events = new TopicExchange(EVENTS);
        var dead = new TopicExchange(DEAD_EXCHANGE);
        var parking = QueueBuilder.durable(DEAD_QUEUE).quorum().build();
        var declarations = new ArrayList<Declarable>();
        declarations.add(events);
        declarations.add(dead);
        declarations.add(parking);
        declarations.add(BindingBuilder.bind(parking).to(dead).with("#"));

        Map<String, Queue> queues = new LinkedHashMap<>();
        for (Route route : Route.values()) {
            var queue = queues.computeIfAbsent(queueFor(route), name -> {
                // Preserve the original routing key. Quorum DLX forwarding retains messages until confirmed.
                var work = QueueBuilder.durable(name).quorum().deadLetterExchange(DEAD_EXCHANGE)
                        .withArgument("x-overflow", "reject-publish")
                        .withArgument("x-dead-letter-strategy", "at-least-once").build();
                declarations.add(work);
                return work;
            });
            declarations.add(BindingBuilder.bind(queue).to(events).with(route.key()));
        }
        return new Declarables(declarations);
    }
}
