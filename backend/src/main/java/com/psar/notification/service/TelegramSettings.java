package com.psar.notification.service;

import com.psar.messaging.jobs.QueuedJobs;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Map;

@Getter
@Setter
@QueuedJobs
@ConfigurationProperties("app.telegram")
public class TelegramSettings {
    private boolean enabled;
    private String botToken;
    /** Explicit admin opt-ins verified by the operator, keyed by user ID. */
    private Map<Long, String> verifiedChats = Map.of();

    boolean configured(long userId) {
        String chat = verifiedChats.get(userId);
        return enabled && botToken != null && !botToken.isBlank() && chat != null && chat.matches("[0-9]+");
    }
}
