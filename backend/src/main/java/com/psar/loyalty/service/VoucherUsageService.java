package com.psar.loyalty.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * A voucher is used inside the checkout transaction and given back when the order is cancelled, expires or is
 * refunded (all through OrderWorkflow). Status only changes through {@code RewardRedemptionRepository.markUsed /
 * giveBack}, so one voucher can never pay for two orders.
 */
@Service
@RequiredArgsConstructor
public class VoucherUsageService {

    /**
     * {@code markUsed} (0 rows → 409 VOUCHER_USED, which rolls the whole checkout back). Called by checkout
     * after the promotions' uses, only when pricing applied the voucher.
     * <p>
     * Step 0 version: does nothing. Agent C fills it in.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void claim(Long redemptionId, Long orderId, Instant now) {
        // Step 0: no voucher is ever offered yet
    }

    /**
     * {@code giveBack}: AVAILABLE again, or EXPIRED if past its date. Safe for an order without a voucher or
     * twice. Called by OrderWorkflow on CANCELLED and REFUNDED.
     * <p>
     * Step 0 version: does nothing. Agent C fills it in.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void release(Long orderId, Instant now) {
        // Step 0: nothing was used
    }
}
