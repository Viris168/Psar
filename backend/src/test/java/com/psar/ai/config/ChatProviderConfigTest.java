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
                    "app.ai.deepseek-api-key=fixture", "app.ai.gemini-api-key=fixture", "app.ai.ollama-base-url=http://localhost:11434");

    @Test
    void benchmarkUsesGeminiEvenWithLocalEmbeddingServer() {
        var ai = new AiProperties(true, AiProperties.Provider.GEMINI, "fixture", null, "gemini-3.5-flash-lite",
                "embeddinggemma:300m", java.net.URI.create("http://ollama:11434"),
                java.time.Duration.ofSeconds(45), 1024, 4000, 20, 4, 8, 6, 8192, 16, 2);
        try (var context = BenchmarkProviders.open(ai)) {
            assertThat(context.getBean(ChatModel.class))
                    .isInstanceOf(org.springframework.ai.google.genai.GoogleGenAiChatModel.class);
            assertThat(context.getBean(ChatProvider.class)).isNotNull();
            assertThat(context.containsBean("ollamaChat")).isFalse();
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(ints={401,403,429,503})
    void providerErrorMakesOneRequestAndNoText(int status) throws Exception {
        var server=com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1",0),0);
        var count=new java.util.concurrent.atomic.AtomicInteger();
        server.createContext("/",exchange->{
            count.incrementAndGet();
            try (exchange) {
                exchange.getRequestBody().readAllBytes();
                var bytes=("{\"error\":{\"code\":"+status+",\"message\":\"fixture\"}}")
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type","application/json");
                exchange.sendResponseHeaders(status,bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        var settings=new AiProperties(true,AiProperties.Provider.GEMINI,"fixture",null,"gemini-3.5-flash-lite",
                "fixture",java.net.URI.create("http://localhost"),java.time.Duration.ofSeconds(3),
                1024,4000,20,4,8,6,8192,16,2);
        var options=ChatProviderConfig.geminiHttp(settings).toBuilder()
                .baseUrl("http://127.0.0.1:"+server.getAddress().getPort()+"/").build();
        try (var client=com.google.genai.Client.builder().apiKey("fixture").httpOptions(options).build()) {
            var config=new ChatProviderConfig();
            var provider=config.chatProvider(config.geminiChat(settings,client,config.boundedTools()),settings);
            var text=new StringBuilder();
            org.assertj.core.api.Assertions.assertThatThrownBy(()->provider.stream(
                    java.util.List.of(new org.springframework.ai.chat.messages.UserMessage("fixture")),text::append))
                    .isInstanceOf(RuntimeException.class);
            assertThat(count.get()).isOne();
            assertThat(text).isEmpty();
        } finally {
            server.stop(0);
        }
    }

    @Test
    void disabledDoesNotCreateProviders() {
        runner.withPropertyValues("app.ai.enabled=false").run(context ->
                assertThat(context).doesNotHaveBean(ChatModel.class).doesNotHaveBean(ChatProvider.class));
    }

    @Test
    void constructsOnlySelectedProviderWithoutSendingPrompts() {
        for (String provider : new String[]{"deepseek", "gemini", "ollama"}) {
            runner.withPropertyValues("app.ai.enabled=true", "app.ai.provider=" + provider).run(context ->
                    assertThat(context).hasSingleBean(ChatProvider.class).hasSingleBean(ChatModel.class)
                            .hasBean(provider + "Chat"));
        }
    }
}
