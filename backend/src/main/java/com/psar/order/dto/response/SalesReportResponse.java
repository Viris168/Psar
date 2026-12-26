package com.psar.order.dto.response;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record SalesReportResponse(long deliveredOrders, BigDecimal revenueUsd, List<Bucket> buckets) {
    public record Bucket(LocalDate periodStart, long deliveredOrders, BigDecimal revenueUsd) {}
}
