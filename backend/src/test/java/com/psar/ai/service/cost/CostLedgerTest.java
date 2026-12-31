package com.psar.ai.service.cost;

import com.psar.ai.config.AiProperties;
import com.psar.ai.service.chat.OutputBudget;
import com.psar.ai.service.tool.Actor;
import com.psar.common.exception.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class CostLedgerTest {
    static AiProperties ai() {
        return new AiProperties(true, AiProperties.Provider.GEMINI, null, null, "main", "embed", null, null,
                10, 1, 10, 1, 1, 1, 90, 2, 1);
    }

    @Test void cachedTokens_replaceUncachedPrice_andKeepVersion() {
        var p = CostSettings.Price.parse("test-v1:1:0.5:2");
        assertThat(p.usd(40, 30, 4)).isEqualByComparingTo("0.000033");
        assertThat(p.snapshot()).isEqualTo("test-v1:1:0.5:2");
        assertThat(CostSettings.Price.parse("")).isNull();
        assertThatThrownBy(() -> CostSettings.Price.parse("bad:-1:0:2")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test void assignment_stableWithinConversation_andIncludesControl() {
        var settings = new CostSettings(true, true, 0,0,0, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, true, 50, "flash", "", "");
        assertThat(settings.cohort(new UUID(0, 25))).isEqualTo("TREATMENT");
        assertThat(settings.cohort(new UUID(0, 75))).isEqualTo("CONTROL");
    }

    @Test void killSwitch_blocksPaidRequests_evenWithoutAccounting() {
        var settings = new CostSettings(false, false, 0,0,0, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, true, 100, "flash", "", "");
        var db = mock(JdbcTemplate.class);
        var ledger = new CostLedger(ai(), settings, db, mock(PlatformTransactionManager.class));
        var turn = ledger.turn(new Actor.Turn(4, UUID.randomUUID(), UUID.randomUUID()));
        assertThatThrownBy(() -> turn.wrap((m,d) -> fail("paid inference")).stream(List.of(), s -> {}))
                .isInstanceOf(ApiException.class);
        turn.finish(false);
        verifyNoInteractions(db);
    }

    @Test void disablingLedger_cannotSilentlyDisableConfiguredCaps() {
        var settings = new CostSettings(false, true, 0,0,0,BigDecimal.ONE,BigDecimal.ZERO,
                BigDecimal.ZERO,false,0,"","","");
        assertThatThrownBy(() -> new CostLedger(ai(), settings,null,null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Budget limits");
    }

    @Test void localReplyIsSettledAtZeroEvenWhenPaidInferenceIsDisabled() throws Exception {
        var source = new org.springframework.jdbc.datasource.DriverManagerDataSource(
                "jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
        var db = new JdbcTemplate(source);
        var sql = new org.springframework.core.io.ClassPathResource("db/migration/V20__ai_usage.sql")
                .getContentAsString(java.nio.charset.StandardCharsets.UTF_8)
                .replace("timestamptz", "timestamp with time zone").replace("clock_timestamp()", "current_timestamp");
        db.execute(sql);
        var settings = new CostSettings(true, false, 0,0,0, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, false, 0, "", "", "", true, false, 32, 200, 500, 1000);
        var ledger = new CostLedger(ai(), settings, db,
                new org.springframework.jdbc.datasource.DataSourceTransactionManager(source));
        var turn = ledger.turn(new Actor.Turn(4, UUID.randomUUID(), UUID.randomUUID()));
        turn.finish(true);
        turn.finish(true); // replay/idempotent finish must not produce duplicate accounting
        assertThat(db.queryForObject("""
                select count(*) from ai_usage where route='LOCAL' and status='SUCCESS' and settled
                  and estimated_usd=0 and input_tokens=0 and output_tokens=0 and cached_tokens=0
                """, Long.class)).isEqualTo(1L);
        assertThat(db.queryForObject("select count(*) from ai_usage", Long.class)).isEqualTo(1L);
    }

    @Test void properties_bindWithSafeDefaults() {
        new org.springframework.boot.test.context.runner.ApplicationContextRunner()
                .withUserConfiguration(Defaults.class)
                .run(context -> {
                    var settings = context.getBean(CostSettings.class);
                    assertThat(settings.enabled()).isTrue();
                    assertThat(settings.paidEnabled()).isTrue();
                    assertThat(settings.cohort(UUID.randomUUID())).isEqualTo("OFF");
                    assertThat(settings.moneyCapped()).isFalse();
                    assertThat(settings.localRepliesEnabled()).isFalse();
                    assertThat(settings.adaptiveOutputEnabled()).isFalse();
                    assertThat(settings.policySelectorTokens()).isEqualTo(32);
                });
    }

    @Test void adaptiveBudgetIsBoundedByGlobalCapAndClearedOnFailure() {
        var settings = new CostSettings(false, true, 0,0,0, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, false, 0, "", "", "", true, true, 5, 7, 9, 1000);
        var ledger = new CostLedger(ai(), settings, mock(JdbcTemplate.class), mock(PlatformTransactionManager.class));
        assertThat(ledger.localRepliesEnabled()).isTrue();
        assertThat(ledger.outputTokens(OutputBudget.Kind.POLICY_SELECTOR)).isEqualTo(5);
        assertThat(ledger.outputTokens(OutputBudget.Kind.SIMPLE)).isEqualTo(7);
        assertThat(ledger.outputTokens(OutputBudget.Kind.COMPARISON)).isEqualTo(9);
        assertThat(ledger.outputTokens(OutputBudget.Kind.COMPLEX)).isEqualTo(10);
        var key = new Actor.Turn(4, UUID.randomUUID(), UUID.randomUUID());
        var turn = ledger.turn(key);
        assertThatThrownBy(() -> turn.wrap((m,d) -> {
            assertThat(CostLedger.maxOutputTokens()).isEqualTo(5);
            throw new IllegalStateException("controlled provider failure");
        }, OutputBudget.Kind.POLICY_SELECTOR).stream(List.of(), s -> {})).isInstanceOf(IllegalStateException.class);
        assertThat(CostLedger.maxOutputTokens()).isNull();
        turn.finish(false);
    }

    @Test void adaptiveSettingsBindAndRejectNonPositiveLimits() {
        new org.springframework.boot.test.context.runner.ApplicationContextRunner()
                .withUserConfiguration(Defaults.class)
                .withPropertyValues("app.ai.cost.local-replies-enabled=true", "app.ai.cost.adaptive-output-enabled=true",
                        "app.ai.cost.policy-selector-tokens=24")
                .run(context -> {
                    var settings = context.getBean(CostSettings.class);
                    assertThat(settings.localRepliesEnabled()).isTrue();
                    assertThat(settings.adaptiveOutputEnabled()).isTrue();
                    assertThat(settings.policySelectorTokens()).isEqualTo(24);
                });
        new org.springframework.boot.test.context.runner.ApplicationContextRunner()
                .withUserConfiguration(Defaults.class)
                .withPropertyValues("app.ai.cost.simple-output-tokens=0")
                .run(context -> assertThat(context).hasFailed());
    }

    @org.springframework.boot.context.properties.EnableConfigurationProperties(CostSettings.class)
    static class Defaults {}
}
