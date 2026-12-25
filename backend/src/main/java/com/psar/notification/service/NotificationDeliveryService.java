package com.psar.notification.service;

import com.psar.messaging.event.DomainEvent;
import com.psar.messaging.event.Route;
import com.psar.messaging.outbox.OutboxPublisher;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.Assert;

@Service
@RequiredArgsConstructor
public class NotificationDeliveryService {
    private final JdbcTemplate jdbc;
    private final OutboxPublisher publisher;

    /** Call only for an opted-in recipient, in the same transaction as the APP notification. */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean requestTelegram(long notificationId, String deliveryKey) {
        Assert.hasText(deliveryKey, "Delivery key required");
        var ids = jdbc.queryForList("""
                INSERT INTO notification_deliveries (notification_id, user_id, channel, delivery_key)
                SELECT id, user_id, 'TELEGRAM', ? FROM notifications WHERE id = ? AND channel = 'APP'
                ON CONFLICT (delivery_key, user_id, channel) DO NOTHING RETURNING id
                """, Long.class, deliveryKey, notificationId);
        if (ids.isEmpty()) {
            return false;
        }
        publisher.publish(new DomainEvent(Route.TELEGRAM_SEND, new DomainEvent.Delivery(ids.getFirst())));
        return true;
    }
}
