package com.psar.ai;

import com.psar.ai.config.AiConfig;
import com.psar.ai.config.AiProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class AiConfigTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(AiConfig.class)
            .withPropertyValues("app.ai.gemini-api-key=", "app.ai.chat-model=demo", "app.ai.embedding-model=embed");

    @Test
    void defaultProviderRequiresItsOwnKeyAndRedactsIt() {
        var ai = runner.withPropertyValues("app.ai.enabled=true", "app.ai.gemini-api-key=other",
                "app.ai.deepseek-api-key=");
        ai.run(ctx -> assertThat(ctx).hasFailed());
        ai.withPropertyValues("app.ai.deepseek-api-key=fixture-secret").run(ctx -> {
            var settings = ctx.getBean(AiProperties.class);
            assertThat(settings.provider()).isEqualTo(AiProperties.Provider.DEEPSEEK);
            assertThat(settings.toString()).doesNotContain("fixture-secret");
        });
    }

    @Test
    void bind_disabled_startsWithoutKey() {
        runner.withPropertyValues("app.ai.enabled=false").run(ctx ->
                assertThat(ctx.getBean(AiProperties.class).enabled()).isFalse());
    }

    @Test
    void bind_gemini_requiresKeyAndRedactsIt() {
        var gemini = runner.withPropertyValues("app.ai.enabled=true", "app.ai.provider=gemini");
        gemini.run(ctx -> assertThat(ctx).hasFailed());
        gemini.withPropertyValues("app.ai.gemini-api-key=fixture-secret").run(ctx ->
                assertThat(ctx.getBean(AiProperties.class).toString()).doesNotContain("fixture-secret"));
    }

    @Test
    void bind_ollama_allowsLocalProviderAndRejectsInvalidLimits() {
        var local = runner.withPropertyValues("app.ai.enabled=true", "app.ai.provider=ollama");
        local.run(ctx -> assertThat(ctx).hasNotFailed());
        local.withPropertyValues("app.ai.timeout=PT0S").run(ctx -> assertThat(ctx).hasFailed());
        for (String limit : new String[]{"requests-per-minute", "max-concurrent-streams", "max-streams-per-user",
                "memory-turns", "max-context-tokens", "max-tool-rounds", "max-tool-calls", "max-output-tokens"}) {
            local.withPropertyValues("app.ai." + limit + "=0").run(ctx -> assertThat(ctx).hasFailed());
        }
    }
}
