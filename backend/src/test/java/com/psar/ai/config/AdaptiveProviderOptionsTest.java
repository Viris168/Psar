package com.psar.ai.config;

import com.psar.ai.service.chat.OutputBudget;
import com.psar.ai.service.cost.CostLedger;
import com.psar.ai.service.tool.Actor;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import reactor.core.publisher.Flux;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/** Controlled model adapter; no provider or database socket needed. */
class AdaptiveProviderOptionsTest {
    @ParameterizedTest
    @EnumSource(AiProperties.Provider.class)
    void selectedBudgetReachesEveryProviderAdapter(AiProperties.Provider provider) {
        var settings = new AiProperties(true, provider, "fixture", "fixture", "baseline", "embedding",
                URI.create("http://localhost"), Duration.ofSeconds(5), 256, 1000, 20, 4, 8, 6, 1024, 4, 2);
        new ApplicationContextRunner().withUserConfiguration(CostLedger.class)
                .withBean(AiProperties.class, () -> settings)
                .withBean(JdbcTemplate.class, () -> mock(JdbcTemplate.class))
                .withBean(PlatformTransactionManager.class, () -> mock(PlatformTransactionManager.class))
                .withPropertyValues("app.ai.cost.enabled=false", "app.ai.cost.adaptive-output-enabled=true",
                        "app.ai.cost.simple-output-tokens=64")
                .run(ctx -> {
                    var calls = new AtomicInteger();
                    ChatModel fake = new ChatModel() {
                        @Override public ChatResponse call(Prompt prompt) { throw new AssertionError("sync request"); }
                        @Override public Flux<ChatResponse> stream(Prompt prompt) {
                            calls.incrementAndGet();
                            assertThat(prompt.getOptions().getModel()).isEqualTo("baseline");
                            assertThat(prompt.getOptions().getMaxTokens()).isEqualTo(64);
                            return Flux.just(new ChatResponse(List.of(new Generation(new AssistantMessage("Definition")))));
                        }
                    };
                    var ledger = ctx.getBean(CostLedger.class);
                    var turn = ledger.turn(new Actor.Turn(1, UUID.randomUUID(), UUID.randomUUID()));
                    var client = new ChatProviderConfig().chatProvider(fake, settings);
                    var text = new StringBuilder();
                    turn.wrap(client, OutputBudget.Kind.SIMPLE).stream(
                            List.of(new SystemMessage("fixture"), new UserMessage("What does refurbished mean?")),
                            text::append);
                    turn.finish(true);
                    assertThat(text.toString()).isEqualTo("Definition");
                    assertThat(calls.get()).isEqualTo(1);
                    assertThat(CostLedger.maxOutputTokens()).isNull();
                });
    }
}
