package com.psar.messaging.outbox;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.Assert;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class MessageProcessor {
    private final JdbcTemplate jdbc;
    private final Clock clock;

    /** Each logical consumer has its own claim. Handler writes must join this transaction. */
    @Transactional
    public boolean processOnce(String consumerName, UUID eventId, Runnable handler) {
        Assert.hasText(consumerName, "Consumer name required");
        int inserted = jdbc.update("""
                INSERT INTO processed_messages (consumer_name, event_id, processed_at)
                VALUES (?, ?, ?) ON CONFLICT (consumer_name, event_id) DO NOTHING
                """, consumerName, eventId, clock.instant().atOffset(ZoneOffset.UTC));
        if (inserted == 0) {
            return false;
        }
        handler.run();
        return true;
    }
}
