package com.psar.loyalty.service;

import com.psar.catalog.entity.Product;
import com.psar.common.exception.ConflictException;
import com.psar.common.exception.ErrorCode;
import com.psar.loyalty.entity.PointRule;
import com.psar.loyalty.entity.PointTransaction;
import com.psar.loyalty.entity.PointTransactionType;
import com.psar.loyalty.repository.PointRuleRepository;
import com.psar.loyalty.repository.PointTransactionRepository;
import com.psar.order.entity.Order;
import com.psar.order.entity.OrderStatus;
import com.psar.order.entity.PaymentMethod;
import com.psar.support.CatalogFixtures;
import com.psar.support.IntegrationTest;
import com.psar.support.LoyaltyFixtures;
import com.psar.support.OrderFixtures;
import com.psar.user.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

/** PointsLedger against the real database: rules, lots, FIFO, refunds, expiry. */
class PointsLedgerTest extends IntegrationTest {

    @Autowired
    private CatalogFixtures fixtures;

    @Autowired
    private OrderFixtures orders;

    @Autowired
    private LoyaltyFixtures loyalty;

    @Autowired
    private PointsLedger ledger;

    @Autowired
    private PointRuleRepository pointRuleRepository;

    @Autowired
    private PointTransactionRepository transactionRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private User customer;
    private Product rice;

    @BeforeEach
    void setUp() {
        customer = orders.customer();
        rice = fixtures.product(fixtures.category("Ledger " + System.nanoTime()), "Rice", "5.00", 100, 0);
    }

    @Test
    void earnForOrder_rules_highestStrictlyGreater() {
        assertThat(ledger.pointsFor(new BigDecimal("50.00"), false)).isZero();
        assertThat(ledger.pointsFor(new BigDecimal("50.01"), false)).isEqualTo(1);
        assertThat(ledger.pointsFor(new BigDecimal("100.00"), false)).isEqualTo(1);
        assertThat(ledger.pointsFor(new BigDecimal("100.01"), false)).isEqualTo(5);
        assertThat(ledger.pointsFor(new BigDecimal("60.00"), true)).isEqualTo(2);
        assertThat(ledger.pointsFor(BigDecimal.ZERO, false)).isZero();

        // an inactive rule is ignored, even when it is the highest
        PointRule big = loyalty.rule("200.00", 20, 30);
        assertThat(ledger.pointsFor(new BigDecimal("250.00"), false)).isEqualTo(20);
        big.setActive(false);
        pointRuleRepository.save(big);
        assertThat(ledger.pointsFor(new BigDecimal("250.00"), false)).isEqualTo(5);

        // through earnForOrder: the row and the balance
        Order order = order();
        Instant now = clock.instant();
        int earned = tx(() -> ledger.earnForOrder(order.getId(), customer.getId(), new BigDecimal("100.01"), false,
                now));
        assertThat(earned).isEqualTo(5);
        PointTransaction earn = transactionRepository.findByOrderIdAndType(order.getId(), PointTransactionType.EARN)
                .orElseThrow();
        assertThat(earn.getPoints()).isEqualTo(5);
        assertThat(earn.getRemaining()).isEqualTo(5);
        assertThat(earn.getExpiresAt()).isCloseTo(PointsLedger.lotExpiry(now),
                within(1, ChronoUnit.MILLIS));
        assertThat(loyalty.balance(customer)).isEqualTo(5);

        // exactly $50.00 earns nothing and writes no row
        Order small = order();
        assertThat(tx(() -> ledger.earnForOrder(small.getId(), customer.getId(), new BigDecimal("50.00"), false,
                clock.instant()))).isZero();
        assertThat(transactionRepository.existsByOrderIdAndType(small.getId(), PointTransactionType.EARN)).isFalse();
    }

    @Test
    void earnForOrder_twice_onlyOnce() {
        Order order = order();
        BigDecimal amount = new BigDecimal("120.00");

        assertThat(tx(() -> ledger.earnForOrder(order.getId(), customer.getId(), amount, false, clock.instant())))
                .isEqualTo(5);
        assertThat(tx(() -> ledger.earnForOrder(order.getId(), customer.getId(), amount, false, clock.instant())))
                .isZero();

        assertThat(loyalty.balance(customer)).isEqualTo(5);
        assertThat(loyalty.transactions(customer)).hasSize(1);
    }

    @Test
    void spend_fifoOldestExpiryFirst() {
        Instant now = clock.instant();
        PointTransaction late = loyalty.givePoints(customer, 10, now.plus(Duration.ofDays(300)));
        PointTransaction early = loyalty.givePoints(customer, 4, now.plus(Duration.ofDays(10)));
        PointTransaction middle = loyalty.givePoints(customer, 5, now.plus(Duration.ofDays(100)));

        tx(() -> {
            ledger.spend(customer.getId(), 7, voucherId(), clock.instant());
            return null;
        });

        assertThat(remaining(early)).isZero();
        assertThat(remaining(middle)).isEqualTo(2);
        assertThat(remaining(late)).isEqualTo(10);
        assertThat(loyalty.balance(customer)).isEqualTo(12);
        assertThat(loyalty.ledgerSum(customer)).isEqualTo(12);
        PointTransaction redeem = loyalty.transactions(customer).getFirst();
        assertThat(redeem.getType()).isEqualTo(PointTransactionType.REDEEM);
        assertThat(redeem.getPoints()).isEqualTo(-7);

        // a negative adjustment spends FIFO too
        tx(() -> {
            ledger.adjust(customer.getId(), -3, "correction", null, clock.instant());
            return null;
        });
        assertThat(remaining(middle)).isZero();
        assertThat(remaining(late)).isEqualTo(9);
        assertThat(loyalty.balance(customer)).isEqualTo(9);
    }

    @Test
    void spend_moreThanBalance_409NothingChanged() {
        PointTransaction lot = loyalty.givePoints(customer, 5);

        assertThatThrownBy(() -> tx(() -> {
            ledger.spend(customer.getId(), 6, voucherId(), clock.instant());
            return null;
        })).isInstanceOfSatisfying(ConflictException.class,
                ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.INSUFFICIENT_POINTS));

        assertThat(remaining(lot)).isEqualTo(5);
        assertThat(loyalty.balance(customer)).isEqualTo(5);
        assertThat(loyalty.transactions(customer)).hasSize(1);
    }

    @Test
    void reverseForOrder_ownLotFirstThenFifo() {
        Order order = order();
        PointTransaction other = loyalty.givePoints(customer, 10, clock.instant().plus(Duration.ofDays(5)));
        tx(() -> ledger.earnForOrder(order.getId(), customer.getId(), new BigDecimal("120.00"), false,
                clock.instant()));
        PointTransaction earn = transactionRepository.findByOrderIdAndType(order.getId(), PointTransactionType.EARN)
                .orElseThrow();
        // spend 12: FIFO takes all of the other (earlier) lot, then 2 of the order's own
        tx(() -> {
            ledger.spend(customer.getId(), 12, voucherId(), clock.instant());
            return null;
        });
        assertThat(remaining(other)).isZero();
        assertThat(remaining(earn)).isEqualTo(3);
        loyalty.givePoints(customer, 10);

        int taken = tx(() -> ledger.reverseForOrder(order.getId(), clock.instant()));

        assertThat(taken).isEqualTo(5);
        assertThat(remaining(earn)).isZero();
        assertThat(loyalty.balance(customer)).isEqualTo(8);
        assertThat(loyalty.ledgerSum(customer)).isEqualTo(8);
        PointTransaction refund = transactionRepository.findByOrderIdAndType(order.getId(),
                PointTransactionType.REFUND).orElseThrow();
        assertThat(refund.getPoints()).isEqualTo(-5);
        assertThat(refund.getNote()).isNull();

        // once per order
        assertThat(tx(() -> ledger.reverseForOrder(order.getId(), clock.instant()))).isZero();
        assertThat(loyalty.balance(customer)).isEqualTo(8);
    }

    @Test
    void refund_afterPointsSpent_balanceStopsAtZero() {
        Order order = order();
        tx(() -> ledger.earnForOrder(order.getId(), customer.getId(), new BigDecimal("120.00"), false,
                clock.instant()));
        tx(() -> {
            ledger.spend(customer.getId(), 3, voucherId(), clock.instant());
            return null;
        });

        int taken = tx(() -> ledger.reverseForOrder(order.getId(), clock.instant()));

        assertThat(taken).isEqualTo(2);
        assertThat(loyalty.balance(customer)).isZero();
        assertThat(loyalty.ledgerSum(customer)).isZero();
        PointTransaction refund = transactionRepository.findByOrderIdAndType(order.getId(),
                PointTransactionType.REFUND).orElseThrow();
        assertThat(refund.getPoints()).isEqualTo(-2);
        assertThat(refund.getNote()).contains("3 of the 5");
    }

    @Test
    void reverseForOrder_nothingEarned_noRow() {
        Order order = order();

        assertThat(tx(() -> ledger.reverseForOrder(order.getId(), clock.instant()))).isZero();
        assertThat(transactionRepository.existsByOrderIdAndType(order.getId(), PointTransactionType.REFUND))
                .isFalse();
    }

    @Test
    void expire_expiredLotsOnly_onceAndBalanceMatchesLedger() {
        Instant now = clock.instant();
        PointTransaction old = loyalty.givePoints(customer, 6, now.minus(Duration.ofDays(1)));
        PointTransaction fresh = loyalty.givePoints(customer, 4, now.plus(Duration.ofDays(1)));
        tx(() -> {
            ledger.spend(customer.getId(), 2, voucherId(), clock.instant()); // FIFO: from the old lot
            return null;
        });

        assertThat(tx(() -> ledger.expire(customer.getId(), clock.instant()))).isEqualTo(4);
        assertThat(tx(() -> ledger.expire(customer.getId(), clock.instant()))).isZero();

        assertThat(remaining(old)).isZero();
        assertThat(remaining(fresh)).isEqualTo(4);
        assertThat(loyalty.balance(customer)).isEqualTo(4);
        assertThat(loyalty.ledgerSum(customer)).isEqualTo(4);
        List<PointTransaction> rows = loyalty.transactions(customer);
        assertThat(rows.getFirst().getType()).isEqualTo(PointTransactionType.EXPIRE);
        assertThat(rows.getFirst().getPoints()).isEqualTo(-4);
    }

    private Order order() {
        return orders.order(customer, orders.cityAddress(customer), PaymentMethod.CASH_ON_DELIVERY,
                OrderStatus.CONFIRMED, Map.of(rice, 1));
    }

    /** A REDEEM row must point at a redemption (the voucher's points are not taken by the fixture). */
    private Long voucherId() {
        return loyalty.voucher(customer, loyalty.discountReward(1, "1.00", null)).getId();
    }

    private int remaining(PointTransaction lot) {
        return transactionRepository.findById(lot.getId()).orElseThrow().getRemaining();
    }

    private <T> T tx(Supplier<T> work) {
        return new TransactionTemplate(transactionManager).execute(status -> work.get());
    }
}
