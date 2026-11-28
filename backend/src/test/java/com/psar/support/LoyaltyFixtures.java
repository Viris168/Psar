package com.psar.support;

import com.psar.catalog.entity.Product;
import com.psar.loyalty.entity.PointRule;
import com.psar.loyalty.entity.PointTransaction;
import com.psar.loyalty.entity.PointTransactionType;
import com.psar.loyalty.entity.Reward;
import com.psar.loyalty.entity.RewardRedemption;
import com.psar.loyalty.entity.RewardType;
import com.psar.loyalty.repository.PointRuleRepository;
import com.psar.loyalty.repository.PointTransactionRepository;
import com.psar.loyalty.repository.RewardRedemptionRepository;
import com.psar.loyalty.repository.RewardRepository;
import com.psar.loyalty.service.PointsLedger;
import com.psar.order.entity.Order;
import com.psar.user.entity.User;
import com.psar.user.service.UserPointsService;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Point rules, points, rewards and vouchers for tests.
 * Available in every IntegrationTest: {@code @Autowired LoyaltyFixtures loyalty;}
 * <p>
 * Point rules are shared by every test: IntegrationTest puts back the two seeded rules (> $50 → 1 / 2,
 * > $100 → 5 / 5) after each one, so a test may add or change rules freely. {@link #givePoints} adds a real lot
 * and changes the balance through UserPointsService, so balance = ledger sum still holds.
 */
@TestComponent
@RequiredArgsConstructor
public class LoyaltyFixtures {

    private final PointRuleRepository pointRuleRepository;
    private final PointTransactionRepository transactionRepository;
    private final RewardRepository rewardRepository;
    private final RewardRedemptionRepository redemptionRepository;
    private final UserPointsService userPointsService;
    private final CatalogFixtures catalog;
    private final PlatformTransactionManager transactionManager;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    // ---- point rules and points --------------------------------------------------------------------

    /** A rule; {@code minAmount} must not be 50.00 or 100.00 (the seeded ones) or another rule's. */
    public PointRule rule(String minAmount, int points, int memberPoints) {
        PointRule rule = new PointRule();
        rule.setMinAmount(new BigDecimal(minAmount));
        rule.setPoints(points);
        rule.setMemberPoints(memberPoints);
        return pointRuleRepository.save(rule);
    }

    /** {@code points} that expire a year from now (test clock): an ADJUST lot + the balance. */
    public PointTransaction givePoints(User customer, int points) {
        return givePoints(customer, points, PointsLedger.lotExpiry(clock.instant()));
    }

    /** {@code points} that expire at {@code expiresAt} (may be in the past, for expiry tests). */
    public PointTransaction givePoints(User customer, int points, Instant expiresAt) {
        return tx().execute(s -> {
            userPointsService.change(customer.getId(), points);
            return transactionRepository.save(PointTransaction.lot(customer.getId(), PointTransactionType.ADJUST,
                    points, expiresAt, null, "test points", null, clock.instant()));
        });
    }

    public int balance(User customer) {
        return userPointsService.balance(customer.getId());
    }

    /** What the balance must equal. */
    public long ledgerSum(User customer) {
        return transactionRepository.sumPoints(customer.getId());
    }

    /** Newest first. */
    public List<PointTransaction> transactions(User customer) {
        return transactionRepository.findAllByUserIdOrderByCreatedAtDescIdDesc(customer.getId(), Pageable.ofSize(100))
                .getContent();
    }

    // ---- rewards -----------------------------------------------------------------------------------

    /** {@code amount} off, for {@code pointsCost} points; {@code stock} null = unlimited. */
    public Reward discountReward(int pointsCost, String amount, Integer stock) {
        return reward(RewardType.DISCOUNT_VOUCHER, pointsCost, r -> {
            r.setDiscountAmount(new BigDecimal(amount));
            r.setStock(stock);
        });
    }

    /** One unit of {@code product} free. */
    public Reward freeProductReward(int pointsCost, Product product) {
        return reward(RewardType.FREE_PRODUCT, pointsCost, r -> r.setProductId(product.getId()));
    }

    public Reward freeDeliveryReward(int pointsCost) {
        return reward(RewardType.FREE_DELIVERY, pointsCost, r -> { });
    }

    /** Any reward: active, unlimited stock, vouchers valid 30 days, then {@code customize}. */
    public Reward reward(RewardType type, int pointsCost, Consumer<Reward> customize) {
        Reward reward = new Reward();
        reward.setName(type.name().toLowerCase() + " " + shortId());
        reward.setRewardType(type);
        reward.setPointsCost(pointsCost);
        reward.setCreatedBy(catalog.manager().getId());
        customize.accept(reward);
        return rewardRepository.save(reward);
    }

    public Reward reload(Reward reward) {
        return rewardRepository.findById(reward.getId()).orElseThrow();
    }

    // ---- vouchers ----------------------------------------------------------------------------------

    /**
     * An AVAILABLE voucher for {@code reward}, as if redeemed now (points are NOT taken: give them separately
     * if the test needs the ledger to add up). Expires after the reward's {@code voucherValidDays}.
     */
    public RewardRedemption voucher(User customer, Reward reward) {
        return voucher(customer, reward, clock.instant().plus(Duration.ofDays(reward.getVoucherValidDays())));
    }

    public RewardRedemption voucher(User customer, Reward reward, Instant expiresAt) {
        return redemptionRepository.save(RewardRedemption.of(customer.getId(), reward, reward.getPointsCost(),
                uniqueCode(), expiresAt));
    }

    /** Uses the voucher for {@code order}, as checkout does. */
    public void markUsed(RewardRedemption voucher, Order order) {
        Integer rows = tx().execute(s -> redemptionRepository.markUsed(voucher.getId(), order.getId(),
                clock.instant()));
        if (rows == null || rows != 1) {
            throw new IllegalStateException("voucher " + voucher.getVoucherCode() + " is not AVAILABLE");
        }
    }

    /** Test setup only: sets an AVAILABLE voucher to EXPIRED directly. */
    public void markExpired(RewardRedemption voucher) {
        jdbc.update("update reward_redemptions set status = 'EXPIRED' where id = ? and status = 'AVAILABLE'",
                voucher.getId());
    }

    /** Reloaded, with its current status and used order. */
    public RewardRedemption reload(RewardRedemption voucher) {
        return redemptionRepository.findById(voucher.getId()).orElseThrow();
    }

    /** A code nobody else has: TEST- + 8 random characters. */
    public String uniqueCode() {
        return "TEST-" + shortId().toUpperCase();
    }

    private TransactionTemplate tx() {
        return new TransactionTemplate(transactionManager);
    }

    private static String shortId() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    }
}
