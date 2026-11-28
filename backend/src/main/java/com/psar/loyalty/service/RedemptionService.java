package com.psar.loyalty.service;

import com.psar.common.exception.ConflictException;
import com.psar.common.exception.ErrorCode;
import com.psar.common.exception.NotFoundException;
import com.psar.common.web.PageResponse;
import com.psar.loyalty.dto.response.RedeemResponse;
import com.psar.loyalty.dto.response.RewardProductResponse;
import com.psar.loyalty.dto.response.VoucherResponse;
import com.psar.loyalty.entity.RedemptionStatus;
import com.psar.loyalty.entity.Reward;
import com.psar.loyalty.entity.RewardRedemption;
import com.psar.loyalty.mapper.RewardMapper;
import com.psar.loyalty.repository.RewardRedemptionRepository;
import com.psar.loyalty.repository.RewardRepository;
import com.psar.order.dto.response.OrderSummary;
import com.psar.order.service.OrderLookupService;
import com.psar.user.service.UserPointsService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Customers redeem points for rewards, and see their vouchers. Rules: task/task7.md "Agent B".
 * <p>
 * Redeeming is one transaction: the stock (atomic, row lock on the reward), the voucher row, then the points
 * (atomic, row lock on the customer's profile, through {@link PointsLedger#spend}). Any failure rolls all of it
 * back. Every redeem takes the locks in the same order (reward, then profile), so concurrent redeems queue
 * instead of deadlocking.
 */
@Service
@RequiredArgsConstructor
public class RedemptionService {

    static final String CODE_PREFIX = "PSAR-";
    /** No 0 / O / 1 / I, so a code read aloud or off a screen isn't mistyped. */
    private static final char[] CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".toCharArray();
    private static final int CODE_LENGTH = 8;
    private static final int CODE_ATTEMPTS = 10;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final RewardRepository rewardRepository;
    private final RewardRedemptionRepository redemptionRepository;
    private final PointsLedger pointsLedger;
    private final UserPointsService userPointsService;
    private final OrderLookupService orderLookupService;
    private final RewardProducts rewardProducts;
    private final RewardMapper rewardMapper;
    private final Clock clock;

    /**
     * Buys one {@code reward} with the customer's points: 404 if unknown or inactive, 409 REWARD_OUT_OF_STOCK,
     * 409 INSUFFICIENT_POINTS. The voucher gets a new PSAR-xxxxxxxx code and expires after the reward's
     * {@code voucher_valid_days}.
     */
    @Transactional
    public RedeemResponse redeem(Long userId, UUID rewardPublicId) {
        Instant now = clock.instant();
        Reward reward = rewardRepository.findByPublicId(rewardPublicId).filter(Reward::isActive)
                .orElseThrow(() -> NotFoundException.of("Reward"));
        if (rewardRepository.takeOne(reward.getId()) == 0) {
            throw new ConflictException(ErrorCode.REWARD_OUT_OF_STOCK, "This reward is out of stock");
        }
        RewardRedemption voucher = redemptionRepository.saveAndFlush(RewardRedemption.of(userId, reward,
                reward.getPointsCost(), newCode(), now.plus(Duration.ofDays(reward.getVoucherValidDays()))));
        pointsLedger.spend(userId, reward.getPointsCost(), voucher.getId(), now);
        return new RedeemResponse(toResponse(voucher, null, now), userPointsService.balance(userId));
    }

    /**
     * My vouchers, newest first (the sort parameter is ignored). {@code status}: AVAILABLE = still usable,
     * EXPIRED includes those past their date the nightly job hasn't reached, USED, or null = all.
     */
    @Transactional(readOnly = true)
    public PageResponse<VoucherResponse> listMine(Long userId, RedemptionStatus status, Pageable pageable) {
        Instant now = clock.instant();
        Pageable page = PageRequest.of(pageable.getPageNumber(),
                Math.min(pageable.getPageSize(), AdminRewardService.MAX_PAGE_SIZE));
        Page<RewardRedemption> vouchers = status == null
                ? redemptionRepository.findAllByUserIdOrderByCreatedAtDescIdDesc(userId, page)
                : switch (status) {
                    case AVAILABLE -> redemptionRepository.findUsableByUserId(userId, now, page);
                    case EXPIRED -> redemptionRepository.findExpiredByUserId(userId, now, page);
                    case USED -> redemptionRepository.findAllByUserIdAndStatusOrderByCreatedAtDescIdDesc(userId,
                            RedemptionStatus.USED, page);
                };
        Map<Long, RewardProductResponse> products = rewardProducts.describe(
                vouchers.getContent().stream().map(RewardRedemption::getProductId).toList());
        Map<Long, OrderSummary> orders = new HashMap<>();
        vouchers.getContent().stream().map(RewardRedemption::getUsedOrderId).filter(Objects::nonNull).distinct()
                .forEach(id -> orders.put(id, orderLookupService.summary(id)));
        return PageResponse.from(vouchers.map(v -> rewardMapper.toVoucherResponse(v, statusOf(v, now),
                products.get(v.getProductId()), orders.get(v.getUsedOrderId()))));
    }

    /** VoucherExpiryJob: AVAILABLE vouchers past their date → EXPIRED (points are not given back). */
    @Transactional
    public int expireOverdue() {
        return redemptionRepository.expireOverdue(clock.instant());
    }

    // ---- helpers ---------------------------------------------------------------------------------

    private VoucherResponse toResponse(RewardRedemption voucher, OrderSummary usedOrder, Instant now) {
        return rewardMapper.toVoucherResponse(voucher, statusOf(voucher, now),
                rewardProducts.describe(voucher.getProductId()), usedOrder);
    }

    /** AVAILABLE past its date is shown as EXPIRED, even before the nightly job writes it. */
    private static RedemptionStatus statusOf(RewardRedemption voucher, Instant now) {
        return voucher.getStatus() == RedemptionStatus.AVAILABLE && !voucher.getExpiresAt().isAfter(now)
                ? RedemptionStatus.EXPIRED : voucher.getStatus();
    }

    /** PSAR- + 8 random characters nobody has; a collision is astronomically rare, but retried. */
    private String newCode() {
        for (int attempt = 0; attempt < CODE_ATTEMPTS; attempt++) {
            StringBuilder code = new StringBuilder(CODE_PREFIX);
            for (int i = 0; i < CODE_LENGTH; i++) {
                code.append(CODE_ALPHABET[RANDOM.nextInt(CODE_ALPHABET.length)]);
            }
            if (!redemptionRepository.existsByVoucherCode(code.toString())) {
                return code.toString();
            }
        }
        throw new IllegalStateException("Could not generate a unique voucher code");
    }
}
