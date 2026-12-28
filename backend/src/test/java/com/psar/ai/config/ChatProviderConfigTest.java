package com.psar.ai.config;

import com.psar.ai.service.chat.ChatProvider;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class ChatProviderConfigTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(AiConfig.class, ChatProviderConfig.class)
            .withPropertyValues("app.ai.chat-model=test", "app.ai.embedding-model=test",
                    "app.ai.gemini-api-key=fixture", "app.ai.ollama-base-url=http://localhost:11434");

    @Test
    void benchmarkUsesGeminiEvenWithLocalEmbeddingServer() {
        var ai = new AiProperties(true, AiProperties.Provider.GEMINI, "fixture", "gemini-3.5-flash-lite",
                "embeddinggemma:300m", java.net.URI.create("http://ollama:11434"),
                java.time.Duration.ofSeconds(45), 1024, 4000, 20, 4, 8, 6, 8192, 16, 2);
        try (var context = BenchmarkProviders.open(ai)) {
            assertThat(context.getBean(ChatModel.class))
                    .isInstanceOf(org.springframework.ai.google.genai.GoogleGenAiChatModel.class);
            assertThat(context.getBean(ChatProvider.class)).isNotNull();
            assertThat(context.containsBean("ollamaChat")).isFalse();
        }
    }

    @Test
    void disabledDoesNotCreateProviders() {
        runner.withPropertyValues("app.ai.enabled=false").run(context ->
                assertThat(context).doesNotHaveBean(ChatModel.class).doesNotHaveBean(ChatProvider.class));
    }

    @Test
    void constructsOnlySelectedProviderWithoutSendingPrompts() {
        for (String provider : new String[]{"gemini", "ollama"}) {
            runner.withPropertyValues("app.ai.enabled=true", "app.ai.provider=" + provider).run(context ->
                    assertThat(context).hasSingleBean(ChatProvider.class).hasSingleBean(ChatModel.class)
                            .hasBean(provider + "Chat"));
        }
    }
}
