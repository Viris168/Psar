package com.psar.ai.config;

import com.psar.ai.service.cost.CostLedger;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.chat.prompt.ChatOptions;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.*;

/** Controlled SSE frame fixtures; no sockets, provider calls, or real cache-hit claims. */
class DeepSeekStreamFixtureTest {
    private final AiProperties settings = new AiProperties(true, AiProperties.Provider.DEEPSEEK, null,
            "fixture", "deepseek-v4-pro", "embeddinggemma:300m", URI.create("http://localhost"),
            Duration.ofSeconds(5), 1024, 4000, 20, 4, 8, 6, 8192, 16, 2);
    private final AtomicInteger calls = new AtomicInteger();
    private final AtomicReference<Map<String, Object>> body = new AtomicReference<>();
    private static final String REASONING = """
            {"choices":[{"delta":{"reasoning_content":"hidden"}}]}""";
    private static final String FIRST = """
            {"choices":[{"delta":{"content":"Ready"}}]}""";
    private static final String SECOND = """
            {"choices":[{"delta":{"content":" now."}}]}""";
    private static final String STOP = """
            {"choices":[{"delta":{},"finish_reason":"stop"}]}""";
    private static final String USAGE = """
            {"choices":[],"usage":{"prompt_tokens":40,"completion_tokens":2,"total_tokens":42,"prompt_cache_hit_tokens":10,"prompt_cache_miss_tokens":30}}""";

    private DeepSeekChatModel model(String usage) {
        return new DeepSeekChatModel(settings, request -> {
            calls.incrementAndGet();
            body.set(request);
            return Flux.just(REASONING, FIRST, SECOND, STOP, usage, "[DONE]");
        });
    }

    @Test void enforcesRequestedOutputBudgetWithoutExceedingGlobalLimit() {
        var model = model(USAGE);
        var result = model.call(new Prompt("Hello", ChatOptions.builder().model("deepseek-flash").maxTokens(128).build()));
        assertThat(body.get()).containsEntry("max_tokens", 128).containsEntry("model", "deepseek-flash")
                .containsEntry("thinking", Map.of("type", "disabled"));
        assertThat(result.getResult().getOutput().getText()).isEqualTo("Ready now.");
        assertThat((Object) result.getMetadata().getUsage().getNativeUsage()).isEqualTo(new CostLedger.CacheHit(10));
        model.call(new Prompt("Hello", ChatOptions.builder().maxTokens(2048).build()));
        assertThat(body.get()).containsEntry("max_tokens", 1024);
        assertThatThrownBy(() -> model.call(new Prompt("Hello", ChatOptions.builder().maxTokens(0).build())))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(calls.get()).isEqualTo(2);
    }

    @Test void completedEmptySelectorCanReachRetryButOrdinaryChatStillRejectsIt() {
        var model=new DeepSeekChatModel(settings,request->Flux.just(STOP,USAGE
                .replace("completion_tokens\":2","completion_tokens\":0")
                .replace("total_tokens\":42","total_tokens\":40"),"[DONE]"));
        var prompt=new Prompt("Select");
        assertThatThrownBy(()->model.call(prompt)).isInstanceOf(IllegalStateException.class);
        try(var context=org.mockito.Mockito.mockStatic(CostLedger.class)){
            context.when(CostLedger::policySelector).thenReturn(true);
            assertThat(model.call(prompt).getResult().getOutput().getText()).isEmpty();
        }
    }

    @Test void cacheUsageUnknownWhenHitMetadataIsMissing() {
        var model = model(USAGE.replace(",\"prompt_cache_hit_tokens\":10", ""));
        assertThat((Object) model.call(new Prompt("Hello")).getMetadata().getUsage().getNativeUsage()).isNull();
    }

    @Test void cacheMissIsExplicitZeroNotUnknown() {
        var model = model(USAGE.replace("\"prompt_cache_hit_tokens\":10,\"prompt_cache_miss_tokens\":30",
                "\"prompt_cache_hit_tokens\":0,\"prompt_cache_miss_tokens\":40"));
        assertThat((Object) model.call(new Prompt("Hello")).getMetadata().getUsage().getNativeUsage())
                .isEqualTo(new CostLedger.CacheHit(0));
    }

    @Test void inconsistentCacheMetadataFailsWithoutDiscountingInput() {
        var model = model(USAGE.replace("\"prompt_cache_miss_tokens\":30", "\"prompt_cache_miss_tokens\":29"));
        assertThatThrownBy(() -> model.call(new Prompt("Hello"))).isInstanceOf(IllegalStateException.class);
    }

    @Test void incompleteStreamAndLengthFinishCannotBeAccepted() {
        for (var tail : List.of(List.of(USAGE), List.of(STOP), List.of(STOP.replace("stop", "length"), "[DONE]"))) {
            var model = new DeepSeekChatModel(settings, request ->
                    Flux.concat(Flux.just(FIRST), Flux.fromIterable(tail)));
            assertThatThrownBy(() -> model.call(new Prompt("Hello"))).isInstanceOf(IllegalStateException.class);
        }
    }

    @Test void firstMeaningfulTextArrivesBeforeFinishAndUsage() throws Exception {
        var allowCompletion = Sinks.one();
        var firstText = new CountDownLatch(1);
        var complete = new CountDownLatch(1);
        var failure = new AtomicReference<Throwable>();
        var text = new StringBuffer();
        var model = new DeepSeekChatModel(settings, request -> Flux.concat(
                Flux.just(REASONING, FIRST),
                allowCompletion.asMono().thenMany(Flux.just(SECOND, STOP, USAGE, "[DONE]"))));
        var provider = new ChatProviderConfig().chatProvider(model, settings);
        var worker = Thread.ofVirtual().start(() -> {
            try {
                provider.stream(List.of(new UserMessage("Help me compare laptops")), delta -> {
                    text.append(delta);
                    if (!delta.isBlank()) firstText.countDown();
                });
            } catch (Throwable unexpected) { failure.set(unexpected); }
            finally { complete.countDown(); }
        });
        try {
            // The synthetic upstream is still generating. If a downstream buffer
            // waits for completion, the first meaningful text cannot be received.
            assertThat(firstText.await(3, TimeUnit.SECONDS)).as("first meaningful text in controlled stream").isTrue();
            assertThat(text.toString()).isEqualTo("Ready");
            assertThat(complete.getCount()).isOne();
        } finally {
            allowCompletion.tryEmitEmpty();
            if (!complete.await(5, TimeUnit.SECONDS)) worker.interrupt();
        }
        assertThat(complete.getCount()).isZero();
        assertThat(failure.get()).isNull();
        assertThat(text.toString()).isEqualTo("Ready now.");
    }
}
