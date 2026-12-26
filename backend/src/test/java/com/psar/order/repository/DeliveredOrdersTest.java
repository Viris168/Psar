package com.psar.order.repository;

import com.psar.order.dto.request.ReportRange;
import com.psar.support.CatalogFixtures;
import com.psar.support.IntegrationTest;
import com.psar.support.OrderFixtures;
import com.psar.support.ReportFixtures;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

import static com.psar.support.ReportFixtures.*;
import static org.assertj.core.api.Assertions.assertThat;

@Transactional
class DeliveredOrdersTest extends IntegrationTest {
    @Autowired OrderFixtures orders;
    @Autowired CatalogFixtures catalog;
    @Autowired JdbcTemplate jdbc;

    @Test
    void select_repeatedDeliveryAndRefund_countsOriginalDeliveryOnce() {
        var fixture = ReportFixtures.seed(orders, catalog, jdbc);
        jdbc.update("insert into order_status_history(order_id,status,created_at) values (?,'DELIVERED',?)",
                fixture.januaryOrder(), BOTH.endExclusive().minusHours(1));
        var query = new NamedParameterJdbcTemplate(jdbc);
        String sql = DeliveredOrders.CTE + "select order_id from delivered order by delivered_at";
        assertThat(query.queryForList(sql, DeliveredOrders.parameters(BOTH), Long.class))
                .containsExactly(fixture.januaryOrder(), fixture.februaryOrder());
        assertThat(query.queryForList(sql, DeliveredOrders.parameters(new ReportRange(JAN, JAN)), Long.class))
                .containsExactly(fixture.januaryOrder());
        assertThat(query.queryForList(sql, DeliveredOrders.parameters(new ReportRange(FEB, FEB)), Long.class))
                .containsExactly(fixture.februaryOrder());
        assertThat(query.queryForObject(DeliveredOrders.CTE + "select sum(total_amount) from delivered",
                DeliveredOrders.parameters(BOTH), BigDecimal.class)).isEqualByComparingTo("20.50");
    }
}
