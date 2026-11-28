package com.psar.loyalty.job;

import com.psar.loyalty.entity.PointTransaction;
import com.psar.loyalty.entity.PointTransactionType;
import com.psar.loyalty.repository.PointTransactionRepository;
import com.psar.support.IntegrationTest;
import com.psar.support.LoyaltyFixtures;
import com.psar.support.OrderFixtures;
import com.psar.user.entity.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PointsExpiryJobTest extends IntegrationTest {

    @Autowired
    private PointsExpiryJob job;

    @Autowired
    private OrderFixtures orders;

    @Autowired
    private LoyaltyFixtures loyalty;

    @Autowired
    private PointTransactionRepository transactionRepository;

    @Test
    void expiryJob_expiredLotsOnly_balanceMatchesLedger() {
        Instant now = clock.instant();
        User alice = orders.customer();
        User bob = orders.customer();
        PointTransaction aliceOld = loyalty.givePoints(alice, 6, now.minus(Duration.ofDays(2)));
        PointTransaction aliceNew = loyalty.givePoints(alice, 4, now.plus(Duration.ofDays(2)));
        PointTransaction bobOld = loyalty.givePoints(bob, 9, now.minus(Duration.ofHours(1)));
        PointTransaction bobNew = loyalty.givePoints(bob, 1);

        assertThat(job.expirePoints()).isGreaterThanOrEqualTo(15);

        assertThat(remaining(aliceOld)).isZero();
        assertThat(remaining(aliceNew)).isEqualTo(4);
        assertThat(remaining(bobOld)).isZero();
        assertThat(remaining(bobNew)).isEqualTo(1);
        assertThat(loyalty.balance(alice)).isEqualTo(4);
        assertThat(loyalty.ledgerSum(alice)).isEqualTo(4);
        assertThat(loyalty.balance(bob)).isEqualTo(1);
        assertThat(loyalty.ledgerSum(bob)).isEqualTo(1);

        // idempotent: a second run expires nothing more for them
        job.expirePoints();
        assertThat(loyalty.balance(alice)).isEqualTo(4);
        List<PointTransaction> expired = loyalty.transactions(alice).stream()
                .filter(t -> t.getType() == PointTransactionType.EXPIRE).toList();
        assertThat(expired).singleElement().extracting(PointTransaction::getPoints).isEqualTo(-6);

        // a year later the rest goes too
        clock.advance(Duration.ofDays(366));
        job.expirePoints();
        assertThat(loyalty.balance(alice)).isZero();
        assertThat(loyalty.balance(bob)).isZero();
        assertThat(loyalty.ledgerSum(bob)).isZero();
    }

    private int remaining(PointTransaction lot) {
        return transactionRepository.findById(lot.getId()).orElseThrow().getRemaining();
    }
}
