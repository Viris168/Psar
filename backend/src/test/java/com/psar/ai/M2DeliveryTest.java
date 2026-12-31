package com.psar.ai;

import com.psar.ai.service.action.Proposals;
import com.psar.ai.service.action.PurchaseActions;
import com.psar.ai.service.tool.Actor;
import com.psar.ai.service.tool.StoreTools;
import com.psar.common.exception.NotFoundException;
import com.psar.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.*;

@Import(AiFixtures.class)
@TestPropertySource(properties={"app.ai.enabled=true","app.ai.provider=ollama","app.ai.chat-model=fixture",
        "app.ai.embedding-model=fixture","app.ai.memory.personal-enabled=false","app.ai.memory.redis-enabled=false"})
class M2DeliveryTest extends IntegrationTest {
    @Autowired AiFixtures fixtures;
    @Autowired StoreTools tools;
    @Autowired Actor.Resolver actors;
    @Autowired PurchaseActions actions;
    @Autowired JdbcTemplate jdbc;

    @Test
    @Transactional
    void reconcilesTaskTenAndCreatesOnlyOnePendingOrderWithoutReceiving() {
        var data = fixtures.seed();
        var manager = actors.requireActive(data.manager().getId());
        var customer = actors.requireActive(data.member().getId());
        assertThat(tools.answer(manager,StoreTools.parse("sales 2024-01-01 to 2024-01-31"),"en")).contains("12.50");
        assertThat(tools.answer(manager,StoreTools.parse("sales 2024-01-31 to 2024-02-01"),"en")).contains("20.50");
        assertThat(tools.answer(customer,StoreTools.parse("my points"),"en")).contains("80");
        assertThat(tools.answer(customer,StoreTools.parse("my membership"),"en")).contains("Active membership");
        assertThatThrownBy(() -> tools.answer(customer,StoreTools.parse("order "+data.otherOrder()),"en"))
                .isInstanceOf(NotFoundException.class);
        var costs = List.of(new Proposals.Decisions.Cost(data.product(),new BigDecimal("2.00")));
        var result = actions.confirm(manager,data.action(),costs);
        assertThat(result.status()).isEqualTo(Proposals.Status.CONFIRMED);
        assertThat(actions.confirm(manager,data.action(),costs).poNo()).isEqualTo(result.poNo());
        assertThat(jdbc.queryForObject("select count(*) from purchase_orders",Long.class)).isEqualTo(data.purchaseOrders()+1);
        assertThat(jdbc.queryForObject("select status from purchase_orders where po_no=?",String.class,result.poNo()))
                .isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("select count(*) from audit_logs where action='AI_ACTION' and entity_id=?",
                Long.class,result.poNo())).isOne();
        assertThat(jdbc.queryForObject("select count(*) from stock_movements",Long.class)).isEqualTo(data.movements());
        assertThat(jdbc.queryForObject("select quantity from products where public_id=?",Integer.class,data.product()))
                .isEqualTo(data.stock());
    }
}
