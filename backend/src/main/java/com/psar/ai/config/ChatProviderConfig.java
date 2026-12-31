package com.psar.ai.config;

import com.google.genai.Client;
import com.google.genai.types.HttpOptions;
import com.google.genai.types.HttpRetryOptions;
import org.springframework.retry.support.RetryTemplate;
import com.psar.ai.service.chat.ChatProvider;
import com.psar.ai.service.chat.OutputBudget;
import com.psar.ai.service.cost.CostLedger;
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
    @ConditionalOnProperty(prefix = "app.ai", name = "provider", havingValue = "gemini")
    Client geminiClient(AiProperties settings) {
        // A quota or authentication failure must reach the caller immediately.
        return Client.builder().apiKey(settings.geminiApiKey()).httpOptions(geminiHttp(settings)).build();
    }

    static HttpOptions geminiHttp(AiProperties settings) {
        return HttpOptions.builder().timeout(Math.toIntExact(settings.timeout().toMillis()))
                .retryOptions(HttpRetryOptions.builder().attempts(1)).build();
    }

    @Bean
    @ConditionalOnProperty(prefix = "app.ai", name = "provider", havingValue = "gemini")
    ChatModel geminiChat(AiProperties settings, Client client, ToolCallingManager tools) {
        return GoogleGenAiChatModel.builder().genAiClient(client)
                .retryTemplate(RetryTemplate.builder().maxAttempts(1).build())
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
    @ConditionalOnProperty(prefix = "app.ai", name = "provider", havingValue = "deepseek", matchIfMissing = true)
    ChatModel deepseekChat(AiProperties settings) {
        return new DeepSeekChatModel(settings, java.net.URI.create("https://api.deepseek.com/chat/completions"));
    }

    @Bean
    ChatProvider chatProvider(ChatModel model, AiProperties settings) {
        var client = ChatClient.builder(model).build();
        ChatProvider delegate = (messages, delta) -> {
            var tools = new TurnBudget.Tools(settings);
            try {
                var request = client.prompt().messages(messages)
                        .toolContext(Map.of(BoundedToolCallingManager.BUDGET, tools));
                String route = CostLedger.model();
                Integer budget = CostLedger.maxOutputTokens();
                if (route != null || budget != null) {
                    String modelId = route == null ? settings.chatModel() : route;
                    int limit = budget == null ? settings.maxOutputTokens()
                            : Math.min(settings.maxOutputTokens(), budget);
                    switch (settings.provider()) {
                        case GEMINI -> request.options(GoogleGenAiChatOptions.builder().model(modelId)
                                .maxOutputTokens(limit).build());
                        case DEEPSEEK -> request.options(org.springframework.ai.chat.prompt.ChatOptions.builder()
                                .model(modelId).maxTokens(limit).build());
                        case OLLAMA -> request.options(OllamaChatOptions.builder().model(modelId)
                                .numPredict(limit).build());
                    }
                }
                // Capture on the caller thread. The final stream frame can carry usage without text.
                var usage = CostLedger.observer();
                // Offload blocking consumers with a small bounded prefetch. publishOn
                // dispatches as soon as a frame arrives; it does not wait for a batch.
                // This avoids a synchronous upstream request cycle on every token.
                var overflow = new java.util.concurrent.atomic.AtomicBoolean();
                // Preserve queued final usage before a length error reaches the ledger.
                request.stream().chatResponse().publishOn(reactor.core.scheduler.Schedulers.boundedElastic(), true, 16)
                        .doOnNext(response -> {
                            usage.accept(response);
                            var result = response.getResult();
                            if (result == null || result.getOutput() == null) return;
                            String text = result.getOutput().getText();
                            if (text == null || text.isEmpty() || overflow.get()) return;
                            try {
                                delta.accept(text);
                            } catch (OutputBudget.Incomplete over) {
                                if (!(model instanceof DeepSeekChatModel)) throw over;
                                // Local token estimation can cross its bound before DeepSeek.
                                // Discard excess text while the one bounded response drains.
                                overflow.set(true);
                            }
                        }).blockLast();
                if (overflow.get()) throw OutputBudget.Incomplete.afterProviderDone();
            } finally {
                tools.close();
            }
        };
        return settings.provider() != AiProperties.Provider.OLLAMA
                ? new ProviderGuard(java.time.Clock.systemUTC(),settings.requestsPerMinute()).wrap(delegate)
                : delegate;
    }
}
