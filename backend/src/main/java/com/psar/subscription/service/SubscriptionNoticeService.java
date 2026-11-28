package com.psar.subscription.service;

import com.psar.common.exception.NotFoundException;
import com.psar.subscription.dto.response.SubscriptionNotice;
import com.psar.subscription.entity.UserSubscription;
import com.psar.subscription.repository.UserSubscriptionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Reloads a period for its notification (events carry ids only). */
@Service
@RequiredArgsConstructor
public class SubscriptionNoticeService {

    private final UserSubscriptionRepository subscriptionRepository;

    /** 404 if missing. */
    @Transactional(readOnly = true)
    public SubscriptionNotice notice(Long subscriptionId) {
        UserSubscription s = subscriptionRepository.findById(subscriptionId)
                .orElseThrow(() -> NotFoundException.of("Subscription"));
        return new SubscriptionNotice(s.getPublicId(), s.getPlanName(), s.getStartDate(), s.getEndDate(),
                s.isFreeCityDelivery(), subscriptionRepository.lastActiveEnd(s.getUserId()).orElse(s.getEndDate()));
    }
}
