package com.psar.ai.config;

import com.psar.ai.service.cost.CostLedger;
import com.psar.ai.service.metrics.AiMetrics;
import com.psar.ai.service.metrics.CacheCounters;
import com.psar.ai.service.tool.Actor;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.ai.chat.messages.*;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.*;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import reactor.core.publisher.Flux;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Controlled streaming model, real Spring AI client and PostgreSQL. Run on a scratch database only. */
@EnabledIfEnvironmentVariable(named = "PSAR_TEST_PG_URL", matches = "jdbc:postgresql:.*")
class UsageDashboardIT {
    @ParameterizedTest
    @EnumSource(value = AiProperties.Provider.class, names = {"GEMINI", "DEEPSEEK"})
    void routedStream_finalUsageAndLocalTurn_reachDailyReport(AiProperties.Provider provider) {
        boolean deepseek = provider == AiProperties.Provider.DEEPSEEK;
        String url = System.getenv("PSAR_TEST_PG_URL");
        var admin = new JdbcTemplate(new DriverManagerDataSource(url));
        String schema = "usage_" + UUID.randomUUID().toString().replace("-", "");
        admin.execute("create schema " + schema);
        try {
            var db = new DriverManagerDataSource(url + (url.contains("?") ? "&" : "?") + "currentSchema=" + schema);
            new ResourceDatabasePopulator(new ClassPathResource("db/migration/V20__ai_usage.sql")).execute(db);
            var jdbc = new JdbcTemplate(db);
            new ApplicationContextRunner().withUserConfiguration(CostLedger.class)
                    .withBean(JdbcTemplate.class, () -> jdbc)
                    .withBean(DataSourceTransactionManager.class, () -> new DataSourceTransactionManager(db))
                    .withBean(AiProperties.class, () -> new AiProperties(true, provider,
                            deepseek ? null : "test", deepseek ? "test" : null, "baseline", "embedding", null, java.time.Duration.ofSeconds(5),
                            256, 1000, 20, 4, 8, 6, 1024, 4, 2))
                    .withPropertyValues("app.ai.cost.routing-enabled=true", "app.ai.cost.treatment-percent=100",
                            "app.ai.cost.fast-model=small", "app.ai.cost.fast-price=fixture:1:0.1:2",
                            "app.ai.cost.daily-usd=1")
                    .run(ctx -> {
                        var ledger = ctx.getBean(CostLedger.class);
                        var ai = ctx.getBean(AiProperties.class);
                        ChatModel fake = new ChatModel() {
                            public ChatResponse call(Prompt p) { throw new AssertionError(); }
                            public Flux<ChatResponse> stream(Prompt p) {
                                assertThat(p.getOptions().getModel()).isEqualTo("small");
                                assertThat(p.getOptions().getMaxTokens()).isEqualTo(256);
                                var usage = deepseek ? new DefaultUsage(50, 3, 53, new CostLedger.CacheHit(10))
                                        : new DefaultUsage(50, 3);
                                var metadata = ChatResponseMetadata.builder().usage(usage).build();
                                return Flux.just(new ChatResponse(List.of(new Generation(new AssistantMessage("Hi")))),
                                        new ChatResponse(List.of(), metadata));
                            }
                        };
                        var client = new ChatProviderConfig().chatProvider(fake, ai);
                        var turn = ledger.turn(new Actor.Turn(1, UUID.randomUUID(), UUID.randomUUID()));
                        var text = new StringBuilder();
                        turn.wrap(client).stream(List.of(new SystemMessage("test"), new UserMessage("hello")), text::append);
                        turn.finish(true);
                        assertThat(text.toString()).isEqualTo("Hi");
                        ledger.turn(new Actor.Turn(2, UUID.randomUUID(), UUID.randomUUID())).finish(true);
                        var metrics = new AiMetrics(jdbc, id -> new Actor(id, Actor.Role.ADMIN), Clock.systemUTC(),
                                new CacheCounters(), ledger, 80, 5, 3000);
                        var report = metrics.report(9);
                        assertThat(report.today().successes()).isEqualTo(2);
                        assertThat(report.today().input()).isEqualTo(50);
                        assertThat(report.today().output()).isEqualTo(3);
                        assertThat(report.today().spend()).isEqualByComparingTo(deepseek ? "0.000047" : "0.000056");
                        assertThat(report.remaining()).isEqualByComparingTo(deepseek ? "0.999953" : "0.999944");
                    });
        } finally {
            admin.execute("drop schema " + schema + " cascade");
        }
    }
}
