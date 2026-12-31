package com.psar.ai.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.psar.ai.service.cost.CostLedger;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.*;

class DeepSeekChatModelTest {
    private final AiProperties settings = new AiProperties(true, AiProperties.Provider.DEEPSEEK, null,
            "fixture", "deepseek-v4-pro", "embeddinggemma:300m", URI.create("http://localhost"),
            Duration.ofSeconds(5), 1024, 4000, 20, 4, 8, 6, 8192, 16, 2);
    private final AtomicInteger calls = new AtomicInteger();
    private HttpServer server;
    private volatile String body, authorization;
    private static final String RESPONSE = """
            data: {"choices":[{"delta":{"reasoning_content":"hidden"}}]}

            data: {"choices":[{"delta":{"content":"សួស្តី"}}]}

            data: {"choices":[{"delta":{"content":"!"}}]}

            data: {"choices":[{"delta":{},"finish_reason":"stop"}],"usage":{"prompt_tokens":40,"completion_tokens":2,"total_tokens":42,"prompt_cache_hit_tokens":10,"prompt_cache_miss_tokens":30}}

            data: [DONE]

            """;

    private DeepSeekChatModel serve(int status, String response) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat/completions", exchange -> {
            try (exchange) {
                calls.incrementAndGet();
                authorization = exchange.getRequestHeaders().getFirst("Authorization");
                body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                var bytes = response.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
                exchange.sendResponseHeaders(status, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        return new DeepSeekChatModel(settings, URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/chat/completions"));
    }

    @AfterEach void stop() { if (server != null) server.stop(0); }

    @Test void streamsThroughPsarWithoutReasoning() throws Exception {
        var provider = new ChatProviderConfig().chatProvider(serve(200, RESPONSE), settings);
        var text = new StringBuilder();
        provider.stream(List.of(new UserMessage("Hello")), text::append);
        assertThat(text.toString()).isEqualTo("សួស្តី!");
        assertThat(authorization).isEqualTo("Bearer fixture");
        var json = new ObjectMapper().readTree(body);
        assertThat(json.path("model").asText()).isEqualTo(settings.chatModel());
        assertThat(json.at("/messages/0/content").asText()).isEqualTo("Hello");
        assertThat(json.at("/thinking/type").asText()).isEqualTo("disabled");
        assertThat(json.path("max_tokens").asInt()).isEqualTo(1024);
    }

    @Test void capturesUsageAndFastRoute() throws Exception {
        var result = serve(200, RESPONSE).call(new Prompt("Hello", ChatOptions.builder().model("deepseek-flash").build()));
        var usage = result.getMetadata().getUsage();
        assertThat(usage.getTotalTokens()).isEqualTo(42);
        assertThat((Object) usage.getNativeUsage()).isEqualTo(new CostLedger.CacheHit(10));
        assertThat(body).contains("deepseek-flash");
    }

    @ParameterizedTest @ValueSource(ints = {401, 429, 503})
    void failsOnceWithoutLeakingProviderBody(int status) throws Exception {
        var model = serve(status, "sensitive-error");
        assertThatThrownBy(() -> model.call(new Prompt("Hello")))
                .isInstanceOf(WebClientResponseException.class).hasMessageNotContaining("sensitive-error");
        assertThat(calls.get()).isOne();
    }

    @ParameterizedTest @ValueSource(strings = {"[DONE]", "stop", "42"})
    void rejectsTruncatedOrInvalidResponse(String marker) throws Exception {
        var model = serve(200, RESPONSE.replace(marker, ""));
        assertThatThrownBy(() -> model.call(new Prompt("Hello"))).isInstanceOf(IllegalStateException.class);
    }
}
