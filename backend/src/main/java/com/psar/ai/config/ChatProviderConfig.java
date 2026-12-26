package com.psar.ai.config;

import com.google.genai.Client;
import com.psar.ai.service.chat.ChatProvider;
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

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "app.ai", name = "enabled", havingValue = "true")
class ChatProviderConfig {
    @Bean(destroyMethod = "close")
    @ConditionalOnProperty(prefix = "app.ai", name = "provider", havingValue = "gemini", matchIfMissing = true)
    Client geminiClient(AiProperties settings) {
        return Client.builder().apiKey(settings.geminiApiKey()).build();
    }

    @Bean
    @ConditionalOnProperty(prefix = "app.ai", name = "provider", havingValue = "gemini", matchIfMissing = true)
    ChatModel geminiChat(AiProperties settings, Client client) {
        return GoogleGenAiChatModel.builder().genAiClient(client)
                .defaultOptions(GoogleGenAiChatOptions.builder().model(settings.chatModel())
                        .maxOutputTokens(settings.maxOutputTokens()).build()).build();
    }

    @Bean
    @ConditionalOnProperty(prefix = "app.ai", name = "provider", havingValue = "ollama")
    ChatModel ollamaChat(AiProperties settings) {
        return OllamaChatModel.builder()
                .ollamaApi(OllamaApi.builder().baseUrl(settings.ollamaBaseUrl().toString()).build())
                .defaultOptions(OllamaChatOptions.builder().model(settings.chatModel())
                        .numPredict(settings.maxOutputTokens()).build()).build();
    }

    @Bean
    ChatProvider chatProvider(ChatModel model) {
        var client = ChatClient.builder(model).defaultSystem("""
                You are PSAR's shopping assistant. Follow the specified response language.
                You have no access to live store data or actions. Say when you cannot verify a fact.
                Do not request credentials, payment details, addresses or private costs.
                """).build();
        return (prompt, delta) -> client.prompt().user(prompt).stream().content()
                .publishOn(reactor.core.scheduler.Schedulers.boundedElastic(), 1)
                .doOnNext(delta).blockLast();
    }
}
