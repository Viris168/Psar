package com.psar.loyalty.service;

import com.psar.catalog.entity.Product;
import com.psar.common.exception.ConflictException;
import com.psar.common.exception.ErrorCode;
import com.psar.loyalty.dto.response.VoucherCheck;
import com.psar.loyalty.entity.PointRule;
import com.psar.loyalty.entity.RedemptionStatus;
import com.psar.loyalty.entity.Reward;
import com.psar.loyalty.entity.RewardRedemption;
import com.psar.loyalty.entity.RewardType;
import com.psar.loyalty.repository.PointRuleRepository;
import com.psar.loyalty.repository.RewardRedemptionRepository;
import com.psar.loyalty.repository.RewardRepository;
import com.psar.order.entity.Order;
import com.psar.order.entity.OrderStatus;
import com.psar.order.entity.PaymentMethod;
import com.psar.order.repository.OrderRepository;
import com.psar.order.service.pricing.PricingCalculator;
import com.psar.order.service.pricing.PricingInput;
import com.psar.order.service.pricing.PricingResult;
import com.psar.support.CatalogFixtures;
import com.psar.support.IntegrationTest;
import com.psar.support.LoyaltyFixtures;
import com.psar.support.OrderFixtures;
import com.psar.user.entity.User;
import com.psar.user.entity.UserProfile;
import com.psar.user.repository.UserProfileRepository;
import com.psar.user.service.UserPointsService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

/** Proves the Step 0 loyalty contract: schema and its CHECKs, the atomic updates, first versions. */
class Step0LoyaltySchemaTest extends IntegrationTest {

    @Autowired
    private CatalogFixtures fixtures;

    @Autowired
    private OrderFixtures orders;

    @Autowired
    private LoyaltyFixtures loyalty;

    @Autowired
    private PointRuleRepository pointRuleRepository;

    @Autowired
    private RewardRepository rewardRepository;

    @Autowired
    private RewardRedemptionRepository redemptionRepository;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private UserProfileRepository userProfileRepository;

    @Autowired
    private UserPointsService userPointsService;

    @Autowired
    private PointsLedger ledger;

    @Autowired
    private VoucherService voucherService;

    @Autowired
    private PricingCalculator pricingCalculator;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void seededRules_highestFirst() {
        List<PointRule> rules = pointRuleRepository.findAllByActiveTrueOrderByMinAmountDesc();

        assertThat(rules).extracting(r -> r.getMinAmount().toPlainString()).containsExactly("100.00", "50.00");
        assertThat(rules).extracting(PointRule::getPoints).containsExactly(5, 1);
        assertThat(rules).extracting(PointRule::getMemberPoints).containsExactly(5, 2);
    }

    @Test
    void checks_invalidRowsRejected() {
        User customer = orders.customer();
        Product rice = fixtures.product(fixtures.category("Step0 loyalty checks"), "Rice", "5.00", 10, 0);

        // a reward's fields must match its type
        assertThatThrownBy(() -> loyalty.reward(RewardType.FREE_PRODUCT, 10, r -> { }))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> loyalty.reward(RewardType.DISCOUNT_VOUCHER, 10, r -> r.setProductId(rice.getId())))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> loyalty.reward(RewardType.FREE_DELIVERY, 10,
                r -> r.setDiscountAmount(BigDecimal.ONE))).isInstanceOf(DataIntegrityViolationException.class);

        // a voucher: upper-case code; USED ⇔ an order
        RewardRedemption voucher = loyalty.voucher(customer, loyalty.freeDeliveryReward(10));
        assertThatThrownBy(() -> jdbc.update("update reward_redemptions set voucher_code = lower(voucher_code) "
                + "where id = ?", voucher.getId())).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("update reward_redemptions set status = 'USED' where id = ?",
                voucher.getId())).isInstanceOf(DataIntegrityViolationException.class);

        // ledger rows: an EARN needs its order and a lot; a lot can't have more left than it added
        assertThatThrownBy(() -> jdbc.update("insert into point_transactions (user_id, type, points, remaining, "
                + "expires_at) values (?, 'EARN', 5, 5, now())", customer.getId()))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("insert into point_transactions (user_id, type, points) "
                + "values (?, 'ADJUST', 5)", customer.getId())).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("update point_transactions set remaining = points + 1 "
                + "where id = ?", loyalty.givePoints(customer, 3).getId()))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void earnRow_oncePerOrder() {
        Product rice = fixtures.product(fixtures.category("Step0 loyalty earn"), "Rice", "5.00", 10, 0);
        User customer = orders.customer();
        Order order = orders.order(customer, orders.cityAddress(customer), PaymentMethod.CASH_ON_DELIVERY,
                OrderStatus.CONFIRMED, Map.of(rice, 1));
        String insert = "insert into point_transactions (user_id, type, points, remaining, expires_at, order_id) "
                + "values (?, 'EARN', 1, 1, now() + interval '1 year', ?)";

        jdbc.update(insert, customer.getId(), order.getId());
        assertThatThrownBy(() -> jdbc.update(insert, customer.getId(), order.getId()))
                .isInstanceOf(DataIntegrityViolationException.class);

        // the new order columns
        Order saved = orderRepository.findById(order.getId()).orElseThrow();
        assertThat(saved.isMemberOrder()).isFalse();
        assertThat(saved.getPointsEarned()).isZero();
        assertThat(saved.getRewardRedemptionId()).isNull();
    }

    @Test
    void change_belowZero_409NothingChanged_profileSaveKeepsBalance() {
        User customer = orders.customer();
        loyalty.givePoints(customer, 10);

        assertThatThrownBy(() -> inTx(() -> {
            userPointsService.change(customer.getId(), -11);
            return null;
        })).isInstanceOfSatisfying(ConflictException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INSUFFICIENT_POINTS));
        assertThat(loyalty.balance(customer)).isEqualTo(10);

        // a profile loaded before a points change and saved afterwards doesn't put the old balance back
        UserProfile stale = userProfileRepository.findByUserId(customer.getId()).orElseThrow();
        loyalty.givePoints(customer, 5);
        stale.setFullName("Renamed");
        userProfileRepository.save(stale);
        assertThat(loyalty.balance(customer)).isEqualTo(15);
        assertThat(loyalty.ledgerSum(customer)).isEqualTo(15);
    }

    @Test
    void spendAndAdjust_firstVersions_balanceEqualsLedger() {
        User customer = orders.customer();
        loyalty.givePoints(customer, 30);
        RewardRedemption voucher = loyalty.voucher(customer, loyalty.discountReward(20, "2.00", null));

        inTx(() -> {
            ledger.spend(customer.getId(), 20, voucher.getId(), clock.instant());
            return null;
        });
        assertThatThrownBy(() -> inTx(() -> {
            ledger.spend(customer.getId(), 20, voucher.getId(), clock.instant());
            return null;
        })).isInstanceOf(ConflictException.class);
        assertThat(loyalty.balance(customer)).isEqualTo(10);

        inTx(() -> {
            ledger.adjust(customer.getId(), 5, "goodwill", null, clock.instant());
            ledger.adjust(customer.getId(), -3, "correction", null, clock.instant());
            return null;
        });
        assertThat(loyalty.balance(customer)).isEqualTo(12);
        assertThat(loyalty.ledgerSum(customer)).isEqualTo(12);
        assertThat(loyalty.transactions(customer)).extracting(t -> t.getType() + " " + t.getPoints())
                .containsExactly("ADJUST -3", "ADJUST 5", "REDEEM -20", "ADJUST 30");
        // a lot expires a year after it was added (Postgres keeps microseconds)
        var lot = loyalty.transactions(customer).get(1);
        assertThat(lot.getExpiresAt()).isCloseTo(PointsLedger.lotExpiry(lot.getCreatedAt()),
                within(1, ChronoUnit.MILLIS));
    }

    @Test
    void markUsed_once_giveBack_availableOrExpired() {
        Product rice = fixtures.product(fixtures.category("Step0 loyalty vouchers"), "Rice", "5.00", 10, 0);
        User customer = orders.customer();
        Order order = orders.order(customer, orders.cityAddress(customer), PaymentMethod.CASH_ON_DELIVERY,
                OrderStatus.CONFIRMED, Map.of(rice, 1));
        Order other = orders.order(customer, orders.cityAddress(customer), PaymentMethod.CASH_ON_DELIVERY,
                OrderStatus.CONFIRMED, Map.of(rice, 1));
        Reward reward = loyalty.discountReward(10, "1.00", null);
        RewardRedemption voucher = loyalty.voucher(customer, reward);

        assertThat(markUsed(voucher, order)).isOne();
        assertThat(markUsed(voucher, other)).isZero();
        assertThat(loyalty.reload(voucher).getStatus()).isEqualTo(RedemptionStatus.USED);
        assertThat(loyalty.reload(voucher).getUsedOrderId()).isEqualTo(order.getId());

        assertThat(giveBack(order)).isOne();
        assertThat(giveBack(order)).isZero();
        assertThat(loyalty.reload(voucher).getStatus()).isEqualTo(RedemptionStatus.AVAILABLE);
        assertThat(loyalty.reload(voucher).getUsedOrderId()).isNull();

        // given back after its date → EXPIRED; an expired voucher can't be used
        assertThat(markUsed(voucher, other)).isOne();
        clock.advance(Duration.ofDays(31));
        assertThat(giveBack(other)).isOne();
        assertThat(loyalty.reload(voucher).getStatus()).isEqualTo(RedemptionStatus.EXPIRED);
        RewardRedemption late = loyalty.voucher(customer, reward, clock.instant().minusSeconds(1));
        assertThat(markUsed(late, order)).isZero();
    }

    @Test
    void takeOne_stockNeverBelowZero_staleSaveKeepsStock() {
        Reward one = loyalty.discountReward(10, "1.00", 1);
        Reward unlimited = loyalty.freeDeliveryReward(10);

        assertThat(takeOne(one)).isOne();
        assertThat(takeOne(one)).isZero();
        assertThat(loyalty.reload(one).getStock()).isZero();
        assertThat(takeOne(unlimited)).isOne();
        assertThat(loyalty.reload(unlimited).getStock()).isNull();

        one.setName("Renamed");   // one is stale: stock 1
        rewardRepository.save(one);
        assertThat(loyalty.reload(one).getStock()).isZero();
        assertThat(loyalty.reload(one).getName()).isEqualTo("Renamed");
    }

    /** Until Agents A and C: no points earned, no voucher found, pricing ignores the voucher. */
    @Test
    void firstVersions_nothingEarned_noVoucher_pricingIgnoresVoucher() {
        assertThat(inTx(() -> ledger.earnForOrder(1L, 1L, new BigDecimal("500.00"), false, clock.instant())))
                .isZero();

        VoucherCheck check = voucherService.forCheckout(1L, " test-abc ", clock.instant());
        assertThat(check.offer()).isNull();
        assertThat(check.code()).isEqualTo("TEST-ABC");

        PricingResult result = pricingCalculator.price(new PricingInput(
                List.of(new PricingInput.Line(1L, 2, new BigDecimal("5.00"))), new BigDecimal("1.00"), List.of(),
                new PricingInput.Voucher(9L, PricingInput.VoucherType.DISCOUNT_VOUCHER, new BigDecimal("3.00"),
                        null)));
        assertThat(result.rewardDiscount()).isEqualByComparingTo("0.00");
        assertThat(result.total()).isEqualByComparingTo("11.00");
        assertThat(result.voucherStatus()).isEqualTo(PricingResult.VoucherStatus.NONE);
    }

    private int markUsed(RewardRedemption voucher, Order order) {
        return inTx(() -> redemptionRepository.markUsed(voucher.getId(), order.getId(), clock.instant()));
    }

    private int giveBack(Order order) {
        return inTx(() -> redemptionRepository.giveBack(order.getId(), clock.instant()));
    }

    private int takeOne(Reward reward) {
        return inTx(() -> rewardRepository.takeOne(reward.getId()));
    }

    private <T> T inTx(Supplier<T> work) {
        return new TransactionTemplate(transactionManager).execute(s -> work.get());
    }
}
