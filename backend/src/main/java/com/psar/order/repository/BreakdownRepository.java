package com.psar.order.repository;

import com.psar.common.web.PageResponse;
import com.psar.order.dto.request.ReportRange;
import com.psar.order.dto.response.DeliveryTypeReportResponse;
import com.psar.order.dto.response.ProvinceReportResponse;
import com.psar.order.entity.DeliveryType;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
@RequiredArgsConstructor
public class BreakdownRepository {
    private final NamedParameterJdbcTemplate jdbc;

    public record ProductSales(long productId, String name, long unitsSold, long firstPosition) {}

    private static final String PRODUCTS = DeliveredOrders.CTE + """
            , sales AS (
                SELECT i.product_id,
                       (array_agg(i.product_name ORDER BY d.delivered_at DESC, d.order_id DESC, i.id DESC))[1] AS name,
                       sum(i.quantity - i.free_quantity) AS units
                FROM delivered d JOIN order_items i ON i.order_id = d.order_id
                GROUP BY i.product_id
                HAVING sum(i.quantity - i.free_quantity) > 0
            )
            """;

    public long productCount(ReportRange range) {
        return jdbc.queryForObject(PRODUCTS + "SELECT count(*) FROM sales",
                DeliveredOrders.parameters(range), Long.class);
    }

    // Include both boundary ties in full. Catalog supplies the public UUIDs needed to order them.
    public List<ProductSales> products(ReportRange range, Pageable page) {
        return jdbc.query(PRODUCTS + """
                , ranked AS (
                    SELECT sales.*, rank() OVER ranking AS first_position,
                           count(*) OVER ranking AS last_position
                    FROM sales WINDOW ranking AS (ORDER BY units DESC)
                )
                SELECT * FROM ranked WHERE last_position > :skip AND first_position <= :endRow
                ORDER BY units DESC
                """, parameters(range, page).addValue("endRow", page.getOffset() + page.getPageSize()),
                (rs, row) -> new ProductSales(rs.getLong("product_id"), rs.getString("name"),
                        rs.getLong("units"), rs.getLong("first_position")));
    }

    public PageResponse<ProvinceReportResponse> provinces(ReportRange range, Pageable page) {
        return counts(range, page, "province",
                (rs, row) -> new ProvinceReportResponse(rs.getString(1), rs.getLong(2)));
    }

    public PageResponse<DeliveryTypeReportResponse> deliveryTypes(ReportRange range, Pageable page) {
        return counts(range, page, "delivery_type",
                (rs, row) -> new DeliveryTypeReportResponse(DeliveryType.valueOf(rs.getString(1)), rs.getLong(2)));
    }

    private <T> PageResponse<T> counts(ReportRange range, Pageable page, String column, RowMapper<T> mapper) {
        var params = parameters(range, page);
        long total = jdbc.queryForObject(DeliveredOrders.CTE +
                "SELECT count(DISTINCT " + column + ") FROM delivered", params, Long.class);
        var rows = jdbc.query(DeliveredOrders.CTE + """
                SELECT %s, count(*) FROM delivered
                GROUP BY 1 ORDER BY 2 DESC, 1 ASC LIMIT :size OFFSET :skip
                """.formatted(column), params, mapper);
        return PageResponse.from(new PageImpl<>(rows, page, total));
    }

    private MapSqlParameterSource parameters(ReportRange range, Pageable page) {
        return new MapSqlParameterSource(DeliveredOrders.parameters(range))
                .addValue("skip", page.getOffset()).addValue("size", page.getPageSize());
    }
}
