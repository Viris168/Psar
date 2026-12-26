package com.psar.ai.config;

import com.google.genai.Client;
import com.psar.ai.service.chat.ChatProvider;
import com.psar.ai.service.chat.TurnBudget;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.google.genai.GoogleGenAiChatModel;
import org.springframework.ai.google.genai.GoogleGenAiChatOptions;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.ai.ollama.api.OllamaApi;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Map;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "app.ai", name = "enabled", havingValue = "true")
class ChatProviderConfig {
    @Bean
    ToolCallingManager boundedTools() {
        return new BoundedToolCallingManager(ToolCallingManager.builder().build());
    }

    @Bean(destroyMethod = "close")
    @ConditionalOnProperty(prefix = "app.ai", name = "provider", havingValue = "gemini", matchIfMissing = true)
    Client geminiClient(AiProperties settings) {
        return Client.builder().apiKey(settings.geminiApiKey()).build();
    }

    @Bean
    @ConditionalOnProperty(prefix = "app.ai", name = "provider", havingValue = "gemini", matchIfMissing = true)
    ChatModel geminiChat(AiProperties settings, Client client, ToolCallingManager tools) {
        return GoogleGenAiChatModel.builder().genAiClient(client)
                .toolCallingManager(tools)
                .defaultOptions(GoogleGenAiChatOptions.builder().model(settings.chatModel())
                        .maxOutputTokens(settings.maxOutputTokens()).build()).build();
    }

    @Bean
    @ConditionalOnProperty(prefix = "app.ai", name = "provider", havingValue = "ollama")
    ChatModel ollamaChat(AiProperties settings, ToolCallingManager tools) {
        return OllamaChatModel.builder()
                .ollamaApi(OllamaApi.builder().baseUrl(settings.ollamaBaseUrl().toString()).build())
                .toolCallingManager(tools)
                .defaultOptions(OllamaChatOptions.builder().model(settings.chatModel())
                        .numPredict(settings.maxOutputTokens()).build()).build();
    }

    @Bean
    ChatProvider chatProvider(ChatModel model, AiProperties settings) {
        var client = ChatClient.builder(model).build();
        return (messages, delta) -> {
            var tools = new TurnBudget.Tools(settings);
            try {
                client.prompt().messages(messages).toolContext(Map.of(BoundedToolCallingManager.BUDGET, tools))
                        .stream().content().publishOn(reactor.core.scheduler.Schedulers.boundedElastic(), 1)
                        .doOnNext(delta).blockLast();
            } finally {
                tools.close();
            }
        };
    }
}
