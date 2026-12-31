package com.psar.ai.service.chat;

import com.psar.ai.config.AiProperties;
import lombok.RequiredArgsConstructor;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TurnRecoveryService {
    private static final Duration GRACE = Duration.ofSeconds(15);
    private static final String INTERRUPT = """
            update chat_messages set status='INTERRUPTED', content=''
            where role='ASSISTANT' and status='STREAMING' and attempt_started_at <= ?
            """;
    private final JdbcTemplate jdbc;
    private final AiProperties settings;
    private final Clock clock;

    private OffsetDateTime cutoff() {
        return OffsetDateTime.now(clock).minus(settings.timeout()).minus(GRACE);
    }

    // Run at startup and periodically. Never invoke a provider or tool from recovery.
    @Scheduled(fixedDelayString = "PT30S")
    @SchedulerLock(name = "ai.chat.recover")
    public void recoverStale() {
        jdbc.update(INTERRUPT, cutoff());
    }

    // Also allow an explicit retry before the next sweep, under the conversation lock.
    void recoverConversation(UUID id) {
        jdbc.update(INTERRUPT + " and conversation_id=?", cutoff(), id);
    }
}
