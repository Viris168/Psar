package com.psar.subscription.service;

import com.psar.subscription.dto.response.Membership;
import com.psar.subscription.entity.UserSubscription;
import com.psar.subscription.repository.UserSubscriptionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Who is a member, for every module. A customer is a member at {@code now} ⇔ an ACTIVE period with
 * {@code start_date <= now < end_date}: the dates decide, so a period that ended is not counted even before the
 * expiry job marks it EXPIRED.
 */
@Service
@RequiredArgsConstructor
public class MembershipService {

    private final UserSubscriptionRepository subscriptionRepository;

    @Transactional(readOnly = true)
    public Membership membership(Long userId, Instant now) {
        Optional<UserSubscription> current = subscriptionRepository.findCurrent(userId, now);
        if (current.isEmpty()) {
            return Membership.NONE;
        }
        // renewals start exactly where the previous period ends, so the last ACTIVE end is the chain's end
        Instant until = subscriptionRepository.lastActiveEnd(userId).orElse(current.get().getEndDate());
        return new Membership(true, current.get().getPlanName(), until, current.get().isFreeCityDelivery());
    }

    @Transactional(readOnly = true)
    public boolean isMember(Long userId, Instant now) {
        return subscriptionRepository.findCurrent(userId, now).isPresent();
    }

    @Transactional(readOnly = true)
    public Set<Long> memberIds(Instant now, List<Long> users) {
        return users.isEmpty() ? Set.of() : subscriptionRepository.membersIn(now, users);
    }

    /** User ids of everyone who is a member at {@code now}, by id (for broadcasts, in batches). */
    @Transactional(readOnly = true)
    public Page<Long> memberIds(Instant now, Pageable pageable) {
        return subscriptionRepository.findMemberIds(now, pageable);
    }
}
