package com.psar.loyalty.service;

import com.psar.common.exception.ConflictException;
import com.psar.common.exception.ErrorCode;
import com.psar.loyalty.dto.response.OrderVoucherView;
import com.psar.loyalty.entity.RedemptionStatus;
import com.psar.loyalty.repository.RewardRedemptionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;

/**
 * A voucher is used inside the checkout transaction and given back when the order is cancelled, expires or is
 * refunded (all through OrderWorkflow). Status only changes through {@code RewardRedemptionRepository.markUsed /
 * giveBack}, so one voucher can never pay for two orders.
 */
@Service
@RequiredArgsConstructor
public class VoucherUsageService {

    private final RewardRedemptionRepository redemptionRepository;

    /**
     * {@code markUsed} (0 rows → 409 VOUCHER_USED, which rolls the whole checkout back). Called by checkout
     * after the promotions' uses, only when pricing applied the voucher.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void claim(Long redemptionId, Long orderId, Instant now) {
        if (redemptionRepository.markUsed(redemptionId, orderId, now) != 1) {
            throw new ConflictException(ErrorCode.VOUCHER_USED,
                    "This voucher has just been used or has expired; place the order without it");
        }
    }

    /**
     * {@code giveBack}: AVAILABLE again, or EXPIRED if past its date. Safe for an order without a voucher or
     * twice. Called by OrderWorkflow on CANCELLED and REFUNDED.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void release(Long orderId, Instant now) {
        redemptionRepository.giveBack(orderId, now);
    }

    /**
     * The voucher an order used, for order detail ({@code redemptionId} = {@code orders.reward_redemption_id});
     * empty if none. {@code released}: the order was cancelled / expired / refunded and the voucher given back.
     */
    @Transactional(readOnly = true)
    public Optional<OrderVoucherView> forOrder(Long orderId, Long redemptionId) {
        if (redemptionId == null) {
            return Optional.empty();
        }
        return redemptionRepository.findById(redemptionId).map(voucher -> new OrderVoucherView(
                voucher.getVoucherCode(), voucher.getRewardName(), voucher.getRewardType().name(),
                !(voucher.getStatus() == RedemptionStatus.USED && orderId.equals(voucher.getUsedOrderId()))));
    }
}
