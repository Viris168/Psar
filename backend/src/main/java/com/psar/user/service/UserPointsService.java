package com.psar.user.service;

import com.psar.common.exception.ConflictException;
import com.psar.common.exception.ErrorCode;
import com.psar.user.repository.UserProfileRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The only writer of {@code user_profiles.points_balance}, for the loyalty module's ledger. The balance is a
 * cached sum of {@code point_transactions}: PointsLedger always writes the ledger row and calls {@link #change} in
 * the same transaction. The UPDATE locks the profile row until that transaction ends, so two spends of one
 * customer run one after the other.
 */
@Service
@RequiredArgsConstructor
public class UserPointsService {

    private final UserProfileRepository userProfileRepository;

    /** Adds {@code delta} (±). Below 0 (or a user without a profile) → 409 INSUFFICIENT_POINTS, nothing changes. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void change(Long userId, int delta) {
        if (userProfileRepository.changePoints(userId, delta) == 0) {
            throw new ConflictException(ErrorCode.INSUFFICIENT_POINTS, "Not enough points");
        }
    }

    /** Current balance; 0 for a user without a profile. */
    @Transactional(readOnly = true)
    public int balance(Long userId) {
        return userProfileRepository.findPointsBalance(userId).orElse(0);
    }
}
