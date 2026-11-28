package com.psar.loyalty.service;

import com.psar.loyalty.dto.response.VoucherCheck;
import com.psar.loyalty.entity.RewardRedemption;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/** Vouchers for the checkout quote and checkout (the order module may not read loyalty tables itself). */
@Service
@RequiredArgsConstructor
public class VoucherService {

    /**
     * The entered voucher if this customer can use it at {@code now}: theirs, AVAILABLE, not expired; looked up
     * case-insensitively. Otherwise {@link VoucherCheck#problem} says why (unknown, used, expired). Another
     * customer's code is "not found", never "belongs to someone else".
     * <p>
     * Step 0 version: finds nothing. Agent C fills it in.
     *
     * @param code as the customer typed it; null / blank = none
     */
    @Transactional(readOnly = true)
    public VoucherCheck forCheckout(Long userId, String code, Instant now) {
        return VoucherCheck.none(RewardRedemption.normaliseCode(code));
    }
}
