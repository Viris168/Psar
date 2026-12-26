package com.psar.order.dto.request;

import com.psar.common.exception.BadRequestException;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.*;

class ReportRangeTest {
    @Test
    void monthToDate_utcEvening_usesShopMidnight() {
        var clock = Clock.fixed(Instant.parse("2024-01-31T17:00:00Z"), ZoneOffset.UTC);
        var range = ReportRange.monthToDate(clock);
        assertThat(range.start().toInstant()).isEqualTo(clock.instant());
        assertThat(range.endExclusive().toInstant()).isEqualTo("2024-02-01T17:00:00Z");
    }

    @Test
    void validate_inclusiveRange_allowsLeapYearAndRejectsInvalidDates() {
        var start = LocalDate.of(2024, 1, 1);
        assertThatCode(() -> new ReportRange(start, start.plusDays(365))).doesNotThrowAnyException();
        for (var end : new LocalDate[]{null, start.minusDays(1), start.plusDays(366)}) {
            assertThatThrownBy(() -> new ReportRange(start, end)).isInstanceOf(BadRequestException.class);
        }
    }
}
