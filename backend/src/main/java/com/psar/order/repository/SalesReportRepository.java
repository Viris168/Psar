package com.psar.order.repository;

import com.psar.order.dto.request.ReportGrouping;
import com.psar.order.dto.request.ReportRange;
import com.psar.order.dto.response.SalesReportResponse.Bucket;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

@Repository
@RequiredArgsConstructor
public class SalesReportRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public Map<LocalDate, Bucket> sales(ReportRange range, ReportGrouping grouping) {
        var parameters = new MapSqlParameterSource(DeliveredOrders.parameters(range))
                .addValue("zone", ReportRange.SHOP.getId())
                .addValue("period", grouping.name());
        return jdbc.query(DeliveredOrders.CTE + """
                SELECT CAST(date_trunc(:period, delivered_at AT TIME ZONE :zone) AS date) AS period_start,
                       count(*) AS delivered_orders, sum(total_amount) AS revenue_usd
                FROM delivered
                GROUP BY period_start
                """, parameters, rs -> {
            Map<LocalDate, Bucket> buckets = new HashMap<>();
            while (rs.next()) {
                LocalDate start = rs.getObject("period_start", LocalDate.class);
                buckets.put(start, new Bucket(start, rs.getLong("delivered_orders"), rs.getBigDecimal("revenue_usd")));
            }
            return buckets;
        });
    }
}
