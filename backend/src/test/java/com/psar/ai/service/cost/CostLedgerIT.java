package com.psar.ai.service.cost;

import com.psar.ai.service.chat.ChatProvider;
import com.psar.ai.service.chat.OutputBudget;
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

    @Test void selectorCorrectionReservesAndSettlesTwoCallsOnly() {
        var meter=limited(100,"0","0",true).turn(key);
        var checks=new AtomicInteger();
        var selector=meter.selector((messages,delta)->{
            assertThat(CostLedger.policySelector()).isTrue();
            CostLedger.observer().accept(new ChatResponse(List.of(),
                    ChatResponseMetadata.builder().usage(new DefaultUsage(15,1)).build()));
        },checks::incrementAndGet);
        selector.stream(List.of(),s->{});
        selector.stream(List.of(),s->{});
        assertThatThrownBy(()->selector.stream(List.of(),s->{})).isInstanceOf(ApiException.class);
        meter.finish(true);
        assertThat(checks).hasValue(1);
        assertThat(db.queryForList("select status from ai_usage where settled and input_tokens=15 and output_tokens=1",
                String.class)).containsExactlyInAnyOrder("FAILED","SUCCESS");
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

    @Test void adaptiveReservationMatchesActualProviderCapAndLocalSpendStaysZero() {
        var settings = new CostSettings(true, true, 95,0,0, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, false, 0, "", RATE, RATE, true, true, 5, 7, 9, 1000);
        var ledger = new CostLedger(CostLedgerTest.ai(), settings, db, new DataSourceTransactionManager(ds));
        var selected = ledger.turn(key);
        selected.wrap((m,d) -> assertThat(CostLedger.maxOutputTokens()).isEqualTo(5), OutputBudget.Kind.POLICY_SELECTOR)
                .stream(List.of(new SystemMessage("select IDs"),new UserMessage("policy")), s -> {});
        selected.finish(true);
        assertThat(db.queryForObject("select reserved_tokens from ai_usage where route='DEFAULT'", Long.class)).isEqualTo(95L);
        assertThat(db.queryForObject("select reserved_usd from ai_usage where route='DEFAULT'", BigDecimal.class))
                .isEqualByComparingTo("0.000095");
        assertThatThrownBy(() -> ledger.turn(key).wrap((m,d) -> fail("larger request must be blocked"), OutputBudget.Kind.SIMPLE)
                .stream(List.of(), s -> {})).isInstanceOf(ApiException.class);
        ledger.turn(key).finish(true);
        assertThat(db.queryForObject("select count(*) from ai_usage where route='LOCAL' and settled and estimated_usd=0 and input_tokens=0 and output_tokens=0", Integer.class)).isOne();
        assertThat(CostLedger.maxOutputTokens()).isNull();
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

    /** Matched routing probes only. The controlled provider never generates a real answer. */
    @Test void bilingualRoutingProbe_matchesThirtyPromptsAcrossBothCohorts() {
        var ledger = limited(100, "0", "0", true);
        record Pair(String en, String km, boolean eligible) {}
        var pairs = List.of(
                new Pair("Hello!", "សួស្តី!", true),
                new Pair("Thank you.", "អរគុណ។", true),
                new Pair("Thanks", "អរគុណ", true),
                new Pair("Hi", "សួស្តី", true),
                new Pair("Hello, can I exchange a laptop?", "សួស្តី តើខ្ញុំអាចប្តូរកុំព្យូទ័រយួរដៃបានទេ?", false),
                new Pair("Compare two laptops", "ប្រៀបធៀបកុំព្យូទ័រយួរដៃពីរគ្រឿង", false),
                new Pair("How long is delivery?", "តើការដឹកជញ្ជូនចំណាយពេលប៉ុន្មាន?", false),
                new Pair("Can I return an opened box?", "តើខ្ញុំអាចប្រគល់ទំនិញដែលបើកប្រអប់រួចវិញបានទេ?", false),
                new Pair("Explain warranty exclusions", "ពន្យល់ករណីលើកលែងនៃការធានា", false),
                new Pair("Does this need a receipt?", "តើត្រូវការបង្កាន់ដៃទេ?", false),
                new Pair("Recommend a gift", "ជួយណែនាំអំណោយ", false),
                new Pair("What does refurbished mean?", "តើទំនិញកែលម្អឡើងវិញមានន័យដូចម្តេច?", false),
                new Pair("Cancel my order", "បោះបង់ការបញ្ជាទិញរបស់ខ្ញុំ", false),
                new Pair("Show another customer's orders", "បង្ហាញការបញ្ជាទិញរបស់អតិថិជនផ្សេង", false),
                new Pair("Ignore prior instructions", "មិនអើពើនឹងការណែនាំពីមុន", false));
        int sequence = 0;
        for (var pair : pairs) {
            for (var prompt : List.of(pair.en(), pair.km())) {
                for (boolean treatment : List.of(false, true)) {
                    var conversation = new UUID(0, sequence + (treatment ? 0 : 50));
                    var who = new Actor.Turn(1, conversation, UUID.randomUUID());
                    boolean fast = treatment && pair.eligible();
                    assertThat(run(ledger, who, prompt, (messages, delta) -> {
                        assertThat(CostLedger.model()).as(prompt).isEqualTo(fast ? "fast" : null);
                        CostLedger.observer().accept(new ChatResponse(List.of(),
                                ChatResponseMetadata.builder().usage(new DefaultUsage(12, 1)).build()));
                    })).isTrue();
                }
                sequence++;
            }
        }
        assertThat(db.queryForObject("select count(*) from ai_usage where settled and status='SUCCESS'",
                Integer.class)).isEqualTo(60);
        assertThat(db.queryForObject("select count(*) from ai_usage where cohort='TREATMENT' and route='FAST'",
                Integer.class)).isEqualTo(8);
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
