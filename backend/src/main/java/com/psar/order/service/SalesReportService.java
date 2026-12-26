package com.psar.order.service;

import com.psar.order.dto.request.ReportGrouping;
import com.psar.order.dto.request.ReportRange;
import com.psar.order.dto.response.SalesReportResponse;
import com.psar.order.dto.response.SalesReportResponse.Bucket;
import com.psar.order.repository.SalesReportRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class SalesReportService {

    private static final BigDecimal ZERO_USD = BigDecimal.ZERO.setScale(2);
    private final SalesReportRepository repository;

    @Transactional(readOnly = true)
    public SalesReportResponse sales(ReportRange range, ReportGrouping grouping) {
        var sales = repository.sales(range, grouping);
        List<Bucket> buckets = new ArrayList<>();
        long orders = 0;
        BigDecimal revenue = ZERO_USD;
        boolean monthly = grouping == ReportGrouping.MONTH;
        LocalDate first = monthly ? range.from().withDayOfMonth(1) : range.from();
        ChronoUnit step = monthly ? ChronoUnit.MONTHS : ChronoUnit.DAYS;
        for (LocalDate start = first; !start.isAfter(range.to()); start = start.plus(1, step)) {
            Bucket bucket = sales.getOrDefault(start, new Bucket(start, 0, ZERO_USD));
            buckets.add(bucket);
            orders += bucket.deliveredOrders();
            revenue = revenue.add(bucket.revenueUsd());
        }
        return new SalesReportResponse(orders, revenue, buckets);
    }
}
