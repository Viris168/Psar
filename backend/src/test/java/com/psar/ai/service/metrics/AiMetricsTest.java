package com.psar.ai.service.metrics;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.psar.ai.controller.AiMetricsController;
import com.psar.ai.service.cost.CostLedger;
import com.psar.ai.service.tool.Actor;
import com.psar.common.exception.ForbiddenException;
import com.psar.common.security.AuthenticatedUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.access.prepost.PreAuthorize;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class AiMetricsTest {
    private final JdbcTemplate db = new JdbcTemplate(new DriverManagerDataSource(
            "jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1"));
    private final Actor.Resolver actors = mock(Actor.Resolver.class);
    private final CostLedger ledger = mock(CostLedger.class);
    private final CacheCounters cache = new CacheCounters();
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-29T01:00:00Z"), ZoneOffset.UTC);
    private final AiMetrics metrics = new AiMetrics(db, actors, clock, cache, ledger, 80, 5, 3000);

    @BeforeEach void init() throws Exception {
        var sql = new ClassPathResource("db/migration/V20__ai_usage.sql").getContentAsString(StandardCharsets.UTF_8)
                .replace("timestamptz","timestamp with time zone").replace("clock_timestamp()", "current_timestamp");
        db.execute(sql);
        when(actors.requireActive(1)).thenReturn(new Actor(1, Actor.Role.ADMIN));
    }

    @Test void report_demotedAdmin_isDeniedBeforeLedgerRead() throws Exception {
        var method = AiMetricsController.class.getMethod("report", AuthenticatedUser.class);
        assertThat(method.getAnnotation(PreAuthorize.class).value()).isEqualTo("hasRole('ADMIN')");
        for (var role : new Actor.Role[]{Actor.Role.CUSTOMER, Actor.Role.STAFF, Actor.Role.MANAGER}) {
            when(actors.requireActive(1)).thenReturn(new Actor(1, role));
            assertThatThrownBy(() -> metrics.report(1)).isInstanceOf(ForbiddenException.class);
        }
        verifyNoInteractions(ledger);
    }

    @Test void report_empty_returnsNoFakePercentilesOrLimit() {
        var result = metrics.report(1);
        assertThat(result.today().requests()).isZero();
        assertThat(result.today().p95()).isNull();
        assertThat(result.remaining()).isNull();
        assertThat(result.routes()).isEmpty();
        assertThat(result.days()).isEmpty();
        assertThat(result.providerCache()).isEqualTo(new AiMetrics.ProviderCache(0,0,0));
    }

    @Test void report_mixedUsage_aggregatesUtcAndWithholdsPrivateFields() throws Exception {
        var id = UUID.randomUUID();
        db.update("""
            insert into ai_usage (id,created_at,user_id,conversation_id,model,route,cohort,
              input_tokens,cached_tokens,output_tokens,estimated_usd,reserved_usd,latency_ms,status,settled,error_code)
            values
            (random_uuid(),'2026-12-29 00:05:00+00',1,?,'test','DEFAULT','CONTROL',30,5,6,1.25,2,3500,'SUCCESS',true,null),
            (random_uuid(),'2026-12-29 00:06:00+00',1,?,'test','DEFAULT','CONTROL',null,null,null,null,0.5,8000,'FAILED',false,'429'),
            (random_uuid(),'2026-12-29 00:07:00+00',1,?,'local','LOCAL','TREATMENT',0,0,0,0,0,250,'SUCCESS',true,null),
            (random_uuid(),'2026-12-29 06:59:00+07',1,?,'test','DEFAULT','CONTROL',1,0,1,9,9,9000,'SUCCESS',true,null)
            """, id,id,id,id);
        when(ledger.dailyLimitUsd()).thenReturn(new BigDecimal("2.00"));
        cache.vector(false);
        cache.reference(true);
        var controller = new AiMetricsController(metrics);
        var response = controller.report(new AuthenticatedUser(1L, id, "private@psar.test", "ADMIN"));
        assertThat(response.getHeaders().getCacheControl()).contains("no-store");
        var report = response.getBody();
        assertThat(report.today().requests()).isEqualTo(3);
        assertThat(report.today().p95()).isEqualTo(3500);
        assertThat(report.today().limited()).isEqualTo(1);
        assertThat(report.today().cached()).isNull();
        assertThat(report.today().unknown()).isEqualTo(1);
        assertThat(report.remaining()).isEqualByComparingTo("0.25");
        assertThat(report.days()).hasSize(2);
        assertThat(report.models()).hasSize(2);
        assertThat(report.cohorts()).hasSize(2);
        assertThat(report.cache()).isEqualTo(new CacheCounters.Snapshot(1,0,0,1));
        assertThat(report.providerCache()).isEqualTo(new AiMetrics.ProviderCache(1,0,1));
        assertThat(new ObjectMapper().findAndRegisterModules().writeValueAsString(report))
                .doesNotContain(id.toString(),"private@psar.test","conversationId","userId","priceSnapshot");
        db.update("update ai_usage set reserved_usd=null where status='FAILED'");
        assertThat(metrics.report(1).remaining()).isNull();
    }

    @Test void providerCache_countsOnlyAdmittedInferenceAndDistinguishesUnknownFromMiss() {
        var id = UUID.randomUUID();
        db.update("""
            insert into ai_usage (id,created_at,user_id,conversation_id,model,route,cohort,
              input_tokens,cached_tokens,output_tokens,estimated_usd,status,settled)
            values
            (random_uuid(),'2026-12-29 00:05:00+00',1,?,'test','DEFAULT','OFF',100,25,5,1,'SUCCESS',true),
            (random_uuid(),'2026-12-29 00:06:00+00',1,?,'test','DEFAULT','OFF',100,0,5,1,'SUCCESS',true),
            (random_uuid(),'2026-12-29 00:07:00+00',1,?,'test','DEFAULT','OFF',100,null,5,1,'SUCCESS',true),
            (random_uuid(),'2026-12-29 00:08:00+00',1,?,'test','DEFAULT','OFF',null,null,null,null,'RESERVED',false),
            (random_uuid(),'2026-12-29 00:09:00+00',1,?,'test','DEFAULT','OFF',0,0,0,0,'BLOCKED',true),
            (random_uuid(),'2026-12-29 00:10:00+00',1,?,'local','LOCAL','OFF',0,0,0,0,'SUCCESS',true)
            """, id,id,id,id,id,id);
        assertThat(metrics.report(1).providerCache()).isEqualTo(new AiMetrics.ProviderCache(1,1,2));
    }
}
