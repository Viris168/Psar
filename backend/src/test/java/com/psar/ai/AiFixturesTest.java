package com.psar.ai;

import com.psar.support.IntegrationTest;
import com.psar.support.LoyaltyFixtures;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;

@Import(AiFixtures.class)
class AiFixturesTest extends IntegrationTest {
    @Autowired AiFixtures fixtures;
    @Autowired LoyaltyFixtures loyalty;
    @Autowired JdbcTemplate jdbc;

    @Test
    @Transactional
    void createsSeparateAccountsAndOnePendingDraft() {
        var data = fixtures.seed();
        assertThat(data.memberChat()).isNotEqualTo(data.otherChat());
        assertThat(loyalty.balance(data.member())).isEqualTo(80);
        assertThat(loyalty.balance(data.other())).isEqualTo(10);
        assertThat(data.stock()).isEqualTo(2);
        assertThat(jdbc.queryForObject("""
                select payload->'items'->0->>'quantity' from ai_pending_actions
                where id=? and user_id=? and status='WAITING'
                """, String.class, data.action(), data.manager().getId())).isEqualTo("5");
    }
}
