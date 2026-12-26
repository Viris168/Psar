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
