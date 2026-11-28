package com.psar.loyalty.service;

import com.psar.loyalty.dto.response.VoucherCheck;
import com.psar.loyalty.dto.response.VoucherOffer;
import com.psar.loyalty.entity.RedemptionStatus;
import com.psar.loyalty.entity.RewardRedemption;
import com.psar.loyalty.repository.RewardRedemptionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/** Vouchers for the checkout quote and checkout (the order module may not read loyalty tables itself). */
@Service
@RequiredArgsConstructor
public class VoucherService {

    private final RewardRedemptionRepository redemptionRepository;

    /**
     * The entered voucher if this customer can use it at {@code now}: theirs, AVAILABLE, not expired; looked up
     * case-insensitively. Otherwise {@link VoucherCheck#problem} says why (unknown, used, expired). Another
     * customer's code is "not found", never "belongs to someone else".
     *
     * @param code as the customer typed it; null / blank = none
     */
    @Transactional(readOnly = true)
    public VoucherCheck forCheckout(Long userId, String code, Instant now) {
        String normalised = RewardRedemption.normaliseCode(code);
        if (normalised == null) {
            return VoucherCheck.none(null);
        }
        RewardRedemption voucher = redemptionRepository.findByVoucherCode(normalised)
                .filter(found -> found.getUserId().equals(userId))
                .orElse(null);
        if (voucher == null) {
            return problem(normalised, "Voucher " + normalised + " was not found");
        }
        if (voucher.getStatus() == RedemptionStatus.USED) {
            return problem(normalised, "Voucher " + normalised + " has already been used");
        }
        if (voucher.getStatus() == RedemptionStatus.EXPIRED || !voucher.getExpiresAt().isAfter(now)) {
            return problem(normalised, "Voucher " + normalised + " has expired");
        }
        return new VoucherCheck(new VoucherOffer(voucher.getId(), normalised, voucher.getRewardName(),
                voucher.getRewardType().name(), voucher.getDiscountAmount(), voucher.getProductId()),
                normalised, null);
    }

    private static VoucherCheck problem(String code, String problem) {
        return new VoucherCheck(null, code, problem);
    }
}
