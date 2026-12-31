package com.psar.ai.service.cost;

import com.psar.ai.config.AiProperties;
import com.psar.ai.service.chat.OutputBudget;
import com.psar.ai.service.tool.Actor;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.web.client.HttpClientErrorException;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;

class BoundedLedgerTest {
    private JdbcTemplate database() throws Exception {
        // Single worker only. PostgreSQL lock contention is covered separately by CostLedgerIT.
        var source = new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID()
                + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
        var db = new JdbcTemplate(source) {
            @Override public void execute(String sql) {
                if (!sql.equals("select pg_advisory_xact_lock(113050001)")) super.execute(sql);
            }
            @Override public <T> T queryForObject(String sql, Class<T> type) {
                return super.queryForObject(sql.replace("clock_timestamp()", "current_timestamp"),type);
            }
        };
        db.execute(new org.springframework.core.io.ClassPathResource("db/migration/V20__ai_usage.sql")
                .getContentAsString(java.nio.charset.StandardCharsets.UTF_8)
                .replace("timestamptz", "timestamp with time zone").replace("clock_timestamp()", "current_timestamp"));
        return db;
    }

    @Test void onlyConsistentCompletedUsageReleasesTheReservation() throws Exception {
        var db = database();
        var source = db.getDataSource();
        var ai = new AiProperties(true,AiProperties.Provider.DEEPSEEK,null,"fixture","mock","embed",null,
                java.time.Duration.ofSeconds(10),1024,1000,20,1,1,6,8192,2,1);
        var settings = new CostSettings(true,true,0,0,0,new BigDecimal("0.50"),BigDecimal.ZERO,
                BigDecimal.ZERO,false,0,"","fixture:1.32:0.044:3.96","",true,true,32,200,500,1000);
        var ledger = new CostLedger(ai,settings,db,new DataSourceTransactionManager(source));
        for (String scenario : List.of("missing","regressed","overflow","throttle","disconnect","timeout","done")) {
            var turn = ledger.turn(new Actor.Turn(1, UUID.randomUUID(), UUID.randomUUID()));
            var failure = catchThrowable(() -> turn.wrap((messages,delta) -> {
                assertThat(CostLedger.maxOutputTokens()).isEqualTo(200);
                assertThat(db.queryForObject("select reserved_usd from ai_usage where status='RESERVED'",BigDecimal.class))
                        .isEqualByComparingTo("0.011605440");
                if (scenario.equals("missing")) return;
                observe(20,4);
                switch (scenario) {
                    case "regressed" -> observe(20,2);
                    case "overflow" -> throw new OutputBudget.Incomplete();
                    case "throttle" -> throw new HttpClientErrorException(org.springframework.http.HttpStatus.TOO_MANY_REQUESTS);
                    case "disconnect" -> throw new java.util.concurrent.CancellationException();
                    case "timeout" -> throw new RuntimeException(new java.util.concurrent.TimeoutException());
                    default -> observe(20,4);
                }
            },OutputBudget.Kind.SIMPLE).stream(List.of(),text -> {}));
            if (List.of("missing","regressed","done").contains(scenario)) assertThat(failure).isNull();
            else assertThat(failure).isInstanceOf(RuntimeException.class);
            turn.finish(failure==null);
            turn.finish(true);
        }
        assertThat(db.queryForObject("select count(*) from ai_usage",Integer.class)).isEqualTo(7);
        assertThat(db.queryForObject("select count(*) from ai_usage where not settled and estimated_usd is null "
                + "and reserved_usd=0.011605440 and input_tokens is null",Integer.class)).isEqualTo(6);
        assertThat(db.queryForObject("select count(*) from ai_usage where error_code='429'",Integer.class)).isOne();
        assertThat(db.queryForObject("select count(*) from ai_usage where error_code='OUTPUT_INCOMPLETE'",Integer.class)).isOne();
        assertThat(db.queryForObject("select estimated_usd from ai_usage where settled",BigDecimal.class))
                .isEqualByComparingTo("0.000042240");
    }

    @Test void terminalUsageCanSettleAFailedAnswerButNeverAnInterruptedStream() throws Exception {
        var db = database();
        var ai = new AiProperties(true,AiProperties.Provider.DEEPSEEK,null,"fixture","mock","embed",null,
                java.time.Duration.ofSeconds(10),1024,1000,20,1,1,6,8192,2,1);
        var settings = new CostSettings(true,true,0,0,0,new BigDecimal("0.50"),BigDecimal.ZERO,
                BigDecimal.ZERO,false,0,"","fixture:1.32:0.044:3.96","",true,true,32,200,500,1000);
        var ledger = new CostLedger(ai,settings,db,new DataSourceTransactionManager(db.getDataSource()));
        String text = """
                {"choices":[{"delta":{"content":"Partial"}}]}""";
        String length = """
                {"choices":[{"delta":{},"finish_reason":"length"}]}""";
        String counts = """
                {"prompt_tokens":40,"completion_tokens":200,"total_tokens":240,"prompt_cache_hit_tokens":10,"prompt_cache_miss_tokens":30}""";
        String usage = "{\"choices\":[],\"usage\":" + counts + "}";
        String inline = length.substring(0,length.length()-1) + ",\"usage\":" + counts + "}";
        for (String scenario : List.of("length","inline","local","localLength","zero","missing","noDone","early","duplicate",
                "badCache","unknownCache","overCap","badTotal","disconnect")) {
            var frames = switch (scenario) {
                case "inline" -> List.of(text,inline,"[DONE]");
                case "localLength" -> List.of(text,text,length,usage,"[DONE]");
                case "zero" -> List.of(text,length,usage.replace(":200",":0").replace(":240",":40"),"[DONE]");
                case "local" -> List.of(text,text,length.replace("length","stop"),usage,"[DONE]");
                case "missing" -> List.of(text,length,"[DONE]");
                case "noDone" -> List.of(text,length,usage);
                case "early" -> List.of(text,usage,length,"[DONE]");
                case "duplicate" -> List.of(text,length,usage,usage,"[DONE]");
                case "badCache" -> List.of(text,length,usage.replace(":30",":29"),"[DONE]");
                case "unknownCache" -> List.of(text,length,usage.replace("\"prompt_cache_hit_tokens\":10,",""),"[DONE]");
                case "overCap" -> List.of(text,length,usage.replace(":200",":201").replace(":240",":241"),"[DONE]");
                case "badTotal" -> List.of(text,length,usage.replace(":240",":241"),"[DONE]");
                case "disconnect" -> List.of(text,length);
                default -> List.of(text,length,usage,"[DONE]");
            };
            var calls = new java.util.concurrent.atomic.AtomicInteger();
            var turn = ledger.turn(new Actor.Turn(1,UUID.randomUUID(),UUID.randomUUID()));
            var provider = com.psar.ai.config.TerminalUsageFixture.provider(ai,frames,calls);
            var delivered = new java.util.concurrent.atomic.AtomicInteger();
            var failure = catchThrowable(() -> turn.wrap(provider,OutputBudget.Kind.SIMPLE)
                    .stream(List.of(new org.springframework.ai.chat.messages.UserMessage("Definition")), delta -> {
                        delivered.incrementAndGet();
                        if (scenario.startsWith("local")) throw new OutputBudget.Incomplete();
                    }));
            assertThat(failure).as(scenario).isInstanceOf(RuntimeException.class);
            assertThat(calls.get()).as(scenario).isOne();
            turn.finish(false);
            var row = db.queryForMap("select * from ai_usage where id=?",turn.id());
            assertThat(row.get("status")).as(scenario).isEqualTo("FAILED");
            boolean settled = List.of("length","inline","local","localLength").contains(scenario);
            assertThat(row.get("settled")).as(scenario).isEqualTo(settled);
            if (settled) {
                assertThat(delivered.get()).isOne();
                assertThat(row.get("error_code")).isEqualTo("OUTPUT_INCOMPLETE");
                assertThat((BigDecimal)row.get("estimated_usd")).isEqualByComparingTo("0.000832040");
            } else {
                assertThat(row.get("estimated_usd")).isNull();
                assertThat((BigDecimal)row.get("reserved_usd")).isEqualByComparingTo("0.011605440");
            }
        }
    }

    private static void observe(int prompt, int completion) {
        CostLedger.observer().accept(new ChatResponse(List.of(), ChatResponseMetadata.builder()
                .usage(new DefaultUsage(prompt,completion)).build()));
    }
}
