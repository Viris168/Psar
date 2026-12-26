package com.psar.order.repository;

import com.psar.order.dto.request.ReportRange;

import java.util.Map;

/** Prefix a report SELECT with CTE and bind parameters(range) via NamedParameterJdbcTemplate. */
public final class DeliveredOrders {
    private DeliveredOrders() {}

    // Find the first delivery before filtering dates so a repeated event cannot move a sale.
    public static final String CTE = """
            WITH delivered AS (
                SELECT o.id AS order_id, o.total_amount, o.province, o.delivery_type, h.delivered_at
                FROM orders o
                JOIN (
                    SELECT order_id, min(created_at) AS delivered_at
                    FROM order_status_history
                    WHERE status = 'DELIVERED'
                    GROUP BY order_id
                ) h ON h.order_id = o.id
                WHERE o.status = 'DELIVERED'
                  AND h.delivered_at >= :start AND h.delivered_at < :endExclusive
            )
            """;

    public static Map<String, Object> parameters(ReportRange range) {
        return Map.of("start", range.start(), "endExclusive", range.endExclusive());
    }
}
