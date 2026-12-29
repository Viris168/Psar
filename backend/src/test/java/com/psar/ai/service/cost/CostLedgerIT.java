package com.psar.ai.service.cost;

import com.psar.ai.service.chat.ChatProvider;
import com.psar.ai.service.tool.Actor;
import com.psar.common.exception.ApiException;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.*;

/** Run against an isolated test DB. Each case creates a disposable schema with only V20. */
@EnabledIfEnvironmentVariable(named="PSAR_TEST_PG_URL", matches="jdbc:postgresql:.*")
class CostLedgerIT {
    private final String schema = "m5_" + UUID.randomUUID().toString().replace("-", "");
    private final String url = System.getenv("PSAR_TEST_PG_URL");
    private final Actor.Turn key = new Actor.Turn(1, UUID.randomUUID(), UUID.randomUUID());
    private JdbcTemplate db;
    private DriverManagerDataSource ds;
    private static final String RATE = "test:1:0.5:1";

    @BeforeEach void setup() {
        new JdbcTemplate(new DriverManagerDataSource(url)).execute("create schema " + schema);
        ds = new DriverManagerDataSource(url + (url.contains("?") ? "&" : "?") + "currentSchema=" + schema);
        new ResourceDatabasePopulator(new ClassPathResource("db/migration/V20__ai_usage.sql")).execute(ds);
        db = new JdbcTemplate(ds);
    }
    @AfterEach void teardown() {
        new JdbcTemplate(new DriverManagerDataSource(url)).execute("drop schema if exists " + schema + " cascade");
    }
    private CostLedger ledger(long perUser, long conversation, String daily, String rate) {
        return new CostLedger(CostLedgerTest.ai(), new CostSettings(true,true,100,perUser,conversation,
                new BigDecimal(daily),BigDecimal.ZERO,BigDecimal.ZERO,true,100,"fast",rate,RATE),
                db,new DataSourceTransactionManager(ds));
    }

    private boolean run(CostLedger ledger, Actor.Turn who, String prompt, ChatProvider provider) {
        var turn = ledger.turn(who);
        boolean ok = false;
        try {
            turn.wrap(provider).stream(List.of(new SystemMessage("system"),new UserMessage(prompt)), s -> {});
            return ok = true;
        } catch (ApiException denied) {
            return false;
        } finally {
            turn.finish(ok);
            turn.finish(ok);
        }
    }

    private CostLedger limited(long request, String userUsd, String conversationUsd, boolean paid) {
        var settings = new CostSettings(true, paid, request, 0, 0, BigDecimal.ZERO,
                new BigDecimal(userUsd), new BigDecimal(conversationUsd), true, 50, "fast", RATE, RATE);
        return new CostLedger(CostLedgerTest.ai(), settings, db, new DataSourceTransactionManager(ds));
    }

    @Test void requestCap_andPaidSwitch_blockBeforeInference_withoutHoldingFunds() {
        assertThat(run(limited(99, "0", "0", true), key, "policy", (m,d) -> fail("request cap"))).isFalse();
        assertThat(run(limited(100, "0", "0", false), key, "policy", (m,d) -> fail("paid switch"))).isFalse();
        assertThat(db.queryForList("""
            select error_code from ai_usage where status='BLOCKED' and settled
                and reserved_tokens=0 and reserved_usd=0
            """, String.class)).containsExactlyInAnyOrder("BUDGET", "DISABLED");
        assertThat(run(limited(100, "0", "0", true), key, "policy", (m,d) -> {})).isTrue();
    }

    @Test void userAndConversationSpending_enforceIndependentLimits() {
        var ledger = limited(0, "0.0002", "0.0001", true);
        assertThat(run(ledger, key, "policy", (m,d) -> {})).isTrue();
        assertThat(run(ledger, key, "policy", (m,d) -> fail("conversation"))).isFalse();
        var second = new Actor.Turn(key.userId(), UUID.randomUUID(), UUID.randomUUID());
        assertThat(run(ledger, second, "policy", (m,d) -> {})).isTrue();
        var third = new Actor.Turn(key.userId(), UUID.randomUUID(), UUID.randomUUID());
        assertThat(run(ledger, third, "policy", (m,d) -> fail("user"))).isFalse();
        assertThat(run(ledger, new Actor.Turn(2, UUID.randomUUID(), UUID.randomUUID()),
                "policy", (m,d) -> {})).isTrue();
    }

    @Test void treatment_routesOnlyEligibleGreetings_andKeepsControlOnDefault() {
        var ledger = limited(0, "0", "0", true);
        var treatment = new Actor.Turn(1, new UUID(0, 25), UUID.randomUUID());
        var control = new Actor.Turn(2, new UUID(0, 75), UUID.randomUUID());
        for (String greeting : List.of("Hello!", "សួស្តី", "អរគុណ")) {
            assertThat(run(ledger, treatment, greeting, (m,d) -> assertThat(CostLedger.model()).isEqualTo("fast"))).isTrue();
            assertThat(run(ledger, control, greeting, (m,d) -> assertThat(CostLedger.model()).isNull())).isTrue();
        }
        assertThat(run(ledger, treatment, "hello, may I return this?", (m,d) -> assertThat(CostLedger.model()).isNull())).isTrue();
    }

    @Test void inconsistentCumulativeUsage_keepsReservationForReview() {
        var ledger = ledger(0, 0, "0.00011", RATE);
        assertThat(run(ledger, key, "policy", (m,d) -> {
            var observer = CostLedger.observer();
            for (var usage : List.of(new DefaultUsage(70,8), new DefaultUsage(7,1))) {
                observer.accept(new ChatResponse(List.of(), ChatResponseMetadata.builder().usage(usage).build()));
            }
        })).isTrue();
        assertThat(db.queryForObject("select settled from ai_usage", Boolean.class)).isFalse();
        assertThat(run(ledger, key, "policy", (m,d) -> fail("unresolved charge"))).isFalse();
    }

    @Test void missingCachedCount_usesHigherPriceToAvoidReleasingBudgetPrematurely() {
        var ledger = ledger(0, 0, "0", "synthetic:1:2:1");
        assertThat(run(ledger, key, "policy", (m,d) -> {
            var metadata = ChatResponseMetadata.builder().usage(new DefaultUsage(40,2)).build();
            CostLedger.observer().accept(new ChatResponse(List.of(), metadata));
        })).isTrue();
        assertThat(db.queryForObject("select estimated_usd from ai_usage", BigDecimal.class))
                .isEqualByComparingTo("0.000082");
    }

    @Test void globalLimit_serializesConcurrentRequests_unknownUsageStillCounts() throws Exception {
        var ledger = ledger(0,0,"0.0001",RATE);
        var requests = new AtomicInteger();
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(6)) {
            var futures = new java.util.ArrayList<Future<Boolean>>();
            for (int i=0;i<6;i++) {
                var who = new Actor.Turn(i+1,UUID.randomUUID(),UUID.randomUUID());
                futures.add(pool.submit(() -> {
                    start.await();
                    return run(ledger, who,"policy",(m,d) -> requests.incrementAndGet());
                }));
            }
            start.countDown();
            int successes = 0;
            for (var future : futures) if (future.get(10,TimeUnit.SECONDS)) successes++;
            assertThat(successes).isEqualTo(1);
        }
        assertThat(requests.get()).isOne();
        assertThat(db.queryForObject("select count(*) from ai_usage where status='BLOCKED'",Integer.class)).isEqualTo(5);
        assertThat(db.queryForObject("select count(*) from ai_usage where not settled",Integer.class)).isOne();
    }

    @Test void finalUsage_releasesUnusedBudget_preservesOldRate_andClearsRoute() {
        var ledger = ledger(0,0,"0.00013",RATE);
        assertThat(run(ledger,key,"hello",(m,d)->{
            assertThat(CostLedger.model()).isEqualTo("fast");
            var observer = CostLedger.observer();
            var response = new ChatResponse(List.of(), ChatResponseMetadata.builder().usage(new DefaultUsage(20,4,30)).build());
            observer.accept(response);
            observer.accept(response);
        })).isTrue();
        assertThat(CostLedger.model()).isNull();
        assertThat(run(ledger,key,"policy",(m,d) -> assertThat(CostLedger.model()).isNull())).isTrue();
        assertThat(db.queryForObject("select estimated_usd from ai_usage where route='FAST'",BigDecimal.class))
                .isEqualByComparingTo("0.00003");
        assertThat(db.queryForObject("select price_snapshot from ai_usage where route='FAST'",String.class)).isEqualTo(RATE);
        assertThat(run(ledger(0,0,"0.00013","v2:2:1:2"),key,"policy",(m,d) -> fail("budget"))).isFalse();
    }

    @Test void failure_keepsReservation_andIsolatesUsers() {
        var ledger = ledger(100,0,"0",RATE);
        assertThatThrownBy(() -> run(ledger,key,"policy",(m,d) -> {
            CostLedger.observer().accept(new ChatResponse(List.of(),
                    ChatResponseMetadata.builder().usage(new DefaultUsage(5,2)).build()));
            throw new CancellationException("private");
        })).isInstanceOf(CancellationException.class);
        assertThat(db.queryForObject("select count(*) from ai_usage where status='FAILED' and not settled and input_tokens is null",Integer.class)).isOne();
        assertThat(run(ledger,new Actor.Turn(1,UUID.randomUUID(),UUID.randomUUID()),"policy",(m,d) -> fail("user"))).isFalse();
        assertThat(run(ledger,new Actor.Turn(2,UUID.randomUUID(),UUID.randomUUID()),"policy",(m,d) -> {})).isTrue();
    }

    @Test void unpricedCall_failsClosedWhenCapped_andLocalStillWorks() {
        var ledger = ledger(0,0,"1","");
        assertThat(run(ledger,key,"policy",(m,d) -> fail("price"))).isFalse();
        ledger.turn(key).finish(true);
        assertThat(db.queryForObject("select count(*) from ai_usage where route='LOCAL' and settled and estimated_usd=0",Integer.class)).isOne();
    }

    @Test void conversationCap_blocksOnlySameChat() {
        var ledger = ledger(0,100,"0",RATE);
        assertThat(run(ledger,key,"policy",(m,d) -> {})).isTrue();
        assertThat(run(ledger,key,"policy",(m,d) -> fail("conversation"))).isFalse();
        assertThat(run(ledger,new Actor.Turn(1,UUID.randomUUID(),UUID.randomUUID()),"policy",(m,d) -> {})).isTrue();
    }

    @Test void utcRollover_resetsDailyCap_andDoesNotForgetOldUsage() {
        var ledger = ledger(100,0,"0.0001",RATE);
        assertThat(run(ledger,key,"policy",(m,d) -> {})).isTrue();
        db.update("update ai_usage set created_at=created_at-interval '24 hours'");
        assertThat(run(ledger,key,"policy",(m,d) -> {})).isTrue();
        assertThat(db.queryForObject("select count(*) from ai_usage",Integer.class)).isEqualTo(2);
    }

    @Test void providerFailure_tracksOnlyErrorCode() {
        var ledger = ledger(0,0,"0",RATE);
        assertThatThrownBy(() -> run(ledger,key,"policy",(m,d) -> {
            throw org.springframework.web.reactive.function.client.WebClientResponseException.create(
                    429, "private", new org.springframework.http.HttpHeaders(), new byte[0], null);
        })).isInstanceOf(org.springframework.web.reactive.function.client.WebClientResponseException.class);
        assertThat(db.queryForObject("select error_code from ai_usage where status='FAILED'",String.class))
                .isEqualTo("429");
    }

    @Test void nativeMetadata_pricesCachedInputAndThinkingOnce() {
        var ledger = ledger(0,0,"0",RATE);
        assertThat(run(ledger,key,"policy",(m,d) -> {
            var usage = new org.springframework.ai.google.genai.metadata.GoogleGenAiUsage(
                    60,4,70,6,20,null,null,null,null,null,null,null);
            CostLedger.observer().accept(new ChatResponse(List.of(),ChatResponseMetadata.builder().usage(usage).build()));
        })).isTrue();
        assertThat(db.queryForObject("select estimated_usd from ai_usage where settled",BigDecimal.class))
                .isEqualByComparingTo("0.00006");
    }
}
