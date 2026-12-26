package com.psar.order.dto.request;

import com.psar.common.exception.BadRequestException;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

/** Inclusive shop dates, converted to a half-open PostgreSQL timestamptz interval. */
public record ReportRange(LocalDate from, LocalDate to) {
    public static final ZoneId SHOP = ZoneId.of("Asia/Phnom_Penh");

    public ReportRange {
        if (from == null || to == null || from.getYear() < 1 || to.getYear() > 9999
                || to.isBefore(from) || ChronoUnit.DAYS.between(from, to) >= 366) {
            throw new BadRequestException("Expected 1 to 366 consecutive calendar days");
        }
    }

    public static ReportRange monthToDate(Clock clock) {
        LocalDate today = LocalDate.now(clock.withZone(SHOP));
        return new ReportRange(today.withDayOfMonth(1), today);
    }

    public OffsetDateTime start() {
        return from.atStartOfDay(SHOP).toOffsetDateTime();
    }

    public OffsetDateTime endExclusive() {
        return to.plusDays(1).atStartOfDay(SHOP).toOffsetDateTime();
    }
}
