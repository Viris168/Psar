package com.psar.order.service;

import com.psar.order.dto.request.ReportRange;
import com.psar.order.dto.response.SalesReportResponse.Bucket;
import com.psar.order.repository.SalesReportRepository;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;

import static com.psar.order.dto.request.ReportGrouping.DAY;
import static com.psar.order.dto.request.ReportGrouping.MONTH;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SalesReportServiceTest {

    private final SalesReportRepository repository = mock(SalesReportRepository.class);
    private final SalesReportService service = new SalesReportService(repository);

    @Test
    void sales_emptyLeapYear_returns366ZeroDays() {
        var range = new ReportRange(LocalDate.of(2024, 1, 1), LocalDate.of(2024, 12, 31));
        when(repository.sales(range, DAY)).thenReturn(Map.of());

        var report = service.sales(range, DAY);

        assertThat(report.deliveredOrders()).isZero();
        assertThat(report.revenueUsd()).isEqualTo(new BigDecimal("0.00"));
        assertThat(report.buckets()).hasSize(366).allSatisfy(bucket -> {
            assertThat(bucket.deliveredOrders()).isZero();
            assertThat(bucket.revenueUsd()).isEqualTo(new BigDecimal("0.00"));
        });
        assertThat(report.buckets().get(59).periodStart()).isEqualTo("2024-02-29");
    }

    @Test
    void sales_partialMonthsAcrossYears_fillsGapAndSumsBuckets() {
        var range = new ReportRange(LocalDate.of(2023, 12, 31), LocalDate.of(2024, 2, 1));
        var december = new Bucket(LocalDate.of(2023, 12, 1), 2, new BigDecimal("2.09"));
        var february = new Bucket(range.to(), 1, new BigDecimal("0.01"));
        when(repository.sales(range, MONTH)).thenReturn(Map.of(
                february.periodStart(), february, december.periodStart(), december));

        var report = service.sales(range, MONTH);

        assertThat(report.deliveredOrders()).isEqualTo(3);
        assertThat(report.revenueUsd()).isEqualTo(new BigDecimal("2.10"));
        assertThat(report.buckets()).containsExactly(december,
                new Bucket(LocalDate.of(2024, 1, 1), 0, new BigDecimal("0.00")), february);
    }
}
