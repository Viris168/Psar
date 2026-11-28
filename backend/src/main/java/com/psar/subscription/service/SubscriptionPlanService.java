package com.psar.subscription.service;

import com.psar.subscription.dto.response.SubscriptionPlanResponse;
import com.psar.subscription.mapper.SubscriptionPlanMapper;
import com.psar.subscription.repository.SubscriptionPlanRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** The plans customers can buy (public). A handful of rows, so a plain list. */
@Service
@RequiredArgsConstructor
public class SubscriptionPlanService {

    private final SubscriptionPlanRepository planRepository;
    private final SubscriptionPlanMapper planMapper;

    /** Active plans, shortest first, then cheapest. */
    @Transactional(readOnly = true)
    public List<SubscriptionPlanResponse> listActive() {
        return planRepository.findAllByActiveTrueOrderByDurationMonthsAscPriceAsc().stream()
                .map(planMapper::toPublicResponse)
                .toList();
    }
}
