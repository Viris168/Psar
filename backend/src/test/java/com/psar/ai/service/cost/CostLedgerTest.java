package com.psar.ai.service.cost;

import com.psar.ai.config.AiProperties;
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
        return new AiProperties(true, AiProperties.Provider.GEMINI, null, "main", "embed", null, null,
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

    @Test void properties_bindWithSafeDefaults() {
        new org.springframework.boot.test.context.runner.ApplicationContextRunner()
                .withUserConfiguration(Defaults.class)
                .run(context -> {
                    var settings = context.getBean(CostSettings.class);
                    assertThat(settings.enabled()).isTrue();
                    assertThat(settings.paidEnabled()).isTrue();
                    assertThat(settings.cohort(UUID.randomUUID())).isEqualTo("OFF");
                    assertThat(settings.moneyCapped()).isFalse();
                });
    }

    @org.springframework.boot.context.properties.EnableConfigurationProperties(CostSettings.class)
    static class Defaults {}
}
