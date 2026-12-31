package com.psar.ai;

import com.psar.ai.service.tool.Actor;
import com.psar.ai.service.tool.StoreTools;
import com.psar.support.CatalogFixtures;
import com.psar.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@Import(AiFixtures.class)
@TestPropertySource(properties={"app.ai.enabled=true","app.ai.provider=ollama","app.ai.chat-model=fixture",
        "app.ai.embedding-model=fixture","app.ai.memory.personal-enabled=false","app.ai.memory.redis-enabled=false"})
@Transactional
class M27ManagerToolsTest extends IntegrationTest {
    @Autowired AiFixtures fixtures;
    @Autowired CatalogFixtures catalog;
    @Autowired JdbcTemplate jdbc;
    @Autowired StoreTools tools;
    @Autowired Actor.Resolver actors;

    @Test
    void lowStock_managerAndAdmin_matchActiveProductsInQuantityOrder() {
        // Keep the global list local to this rollback-only fixture.
        jdbc.update("update products set is_active=false where is_active and quantity <= min_stock");
        var data = fixtures.seed();
        catalog.product(catalog.category("Low"), "Below", "2.00", 1, 2);
        var rows = jdbc.query("""
                select name,sku,quantity,min_stock from products
                where is_active and quantity <= min_stock order by quantity,name limit 5
                """, (rs, i) -> rs.getString("name")+" ("+rs.getString("sku")+") — "
                +rs.getInt("quantity")+" remaining, minimum "+rs.getInt("min_stock"));
        assertThat(rows).hasSize(2);
        var en = String.join("\n", rows);
        for (var account : List.of(data.manager(), data.admin())) {
            var actor = actors.requireActive(account.getId());
            assertThat(tools.answer(actor, StoreTools.parse("low stock"), "en")).isEqualTo(en);
            assertThat(tools.answer(actor, StoreTools.parse("ស្តុកទាប"), "km"))
                    .isEqualTo(en.replace(" remaining, minimum ", " អប្បបរមា "));
        }
    }

    @Test
    void sales_managerAndAdmin_matchPhnomPenhDeliveryDatesAcrossMidnight() {
        var data = fixtures.seed();
        for (var account : List.of(data.manager(), data.admin())) {
            var actor = actors.requireActive(account.getId());
            checkSales(actor, "2024-01-01", "2024-01-31", 1, "12.50");
            checkSales(actor, "2024-01-31", "2024-02-01", 2, "20.50");
        }
    }

    private void checkSales(Actor actor, String from, String to, int count, String revenue) {
        var totals = jdbc.queryForMap("""
                select count(*) as deliveries, sum(total_amount) as usd from orders o
                where o.status='DELIVERED' and (
                    select date(min(h.created_at) at time zone 'Asia/Phnom_Penh')
                    from order_status_history h where h.order_id=o.id and h.status='DELIVERED'
                ) between ? and ?
                """, LocalDate.parse(from), LocalDate.parse(to));
        assertThat(totals.get("deliveries")).isEqualTo((long) count);
        assertThat((BigDecimal) totals.get("usd")).isEqualByComparingTo(revenue);
        String prefix = from+" – "+to+" · "+count;
        assertThat(tools.answer(actor, StoreTools.parse("sales "+from+" to "+to), "en"))
                .isEqualTo(prefix+" delivered orders · USD "+revenue);
        assertThat(tools.answer(actor, StoreTools.parse("ការលក់ "+from+" ដល់ "+to), "km"))
                .isEqualTo(prefix+" ការបញ្ជាទិញបានដឹកជញ្ជូន · USD "+revenue);
    }
}
