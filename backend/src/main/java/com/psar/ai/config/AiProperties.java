package com.psar.ai.config;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.time.Duration;

@Validated
@ConfigurationProperties("app.ai")
public record AiProperties(boolean enabled, @NotNull Provider provider, String geminiApiKey, String deepseekApiKey,
                           String chatModel, String embeddingModel, URI ollamaBaseUrl,
                           @NotNull Duration timeout, @Positive int maxOutputTokens,
                           @Positive int maxInputChars, @Positive int requestsPerMinute,
                           @Positive int maxToolRounds, @Positive int maxToolCalls,
                           @Positive int memoryTurns, @Positive int maxContextTokens,
                           @Positive int maxConcurrentStreams, @Positive int maxStreamsPerUser) {
    /** Must match Flyway V14. Reindex before switching embedding models. */
    public static final int EMBEDDING_DIMENSIONS = 768;

    public enum Provider { GEMINI, DEEPSEEK, OLLAMA }

    @AssertTrue(message = "Set both AI model IDs and the selected provider's credentials or URL")
    public boolean isProviderConfigured() {
        if (!enabled) return true;
        if (!StringUtils.hasText(chatModel) || !StringUtils.hasText(embeddingModel)) return false;
        if (provider == Provider.DEEPSEEK) return StringUtils.hasText(deepseekApiKey);
        if (provider == Provider.GEMINI) return StringUtils.hasText(geminiApiKey);
        return ollamaBaseUrl != null && ollamaBaseUrl.getHost() != null
                && ("http".equalsIgnoreCase(ollamaBaseUrl.getScheme())
                || "https".equalsIgnoreCase(ollamaBaseUrl.getScheme()));
    }

    @AssertTrue(message = "AI timeout must be between 1 ms and 1 day")
    public boolean isTimeoutValid() {
        return timeout != null && timeout.compareTo(Duration.ofMillis(1)) >= 0
                && timeout.compareTo(Duration.ofDays(1)) <= 0;
    }

    @Override
    public String toString() {
        return "AiProperties[enabled=" + enabled + ", provider=" + provider + "]";
    }
}
