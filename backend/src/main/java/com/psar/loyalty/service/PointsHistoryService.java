package com.psar.loyalty.service;

import com.psar.common.web.PageResponse;
import com.psar.loyalty.dto.response.PointTransactionResponse;
import com.psar.loyalty.entity.PointTransaction;
import com.psar.loyalty.entity.RewardRedemption;
import com.psar.loyalty.repository.PointTransactionRepository;
import com.psar.loyalty.repository.RewardRedemptionRepository;
import com.psar.order.dto.response.OrderSummary;
import com.psar.order.service.OrderLookupService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/** A customer's points history page, with order numbers and reward names instead of internal ids. */
@Service
@RequiredArgsConstructor
public class PointsHistoryService {

    static final int MAX_PAGE_SIZE = 100;

    private final PointTransactionRepository transactionRepository;
    private final RewardRedemptionRepository redemptionRepository;
    private final OrderLookupService orderLookupService;

    /** Newest first (the sort of {@code pageable} is ignored). */
    @Transactional(readOnly = true)
    public PageResponse<PointTransactionResponse> history(Long userId, Pageable pageable) {
        Page<PointTransaction> page = transactionRepository.findAllByUserIdOrderByCreatedAtDescIdDesc(userId,
                PageRequest.of(pageable.getPageNumber(), Math.min(pageable.getPageSize(), MAX_PAGE_SIZE)));

        Map<Long, OrderSummary> orders = page.getContent().stream().map(PointTransaction::getOrderId)
                .filter(Objects::nonNull).distinct()
                .collect(Collectors.toMap(Function.identity(), orderLookupService::summary));
        Map<Long, String> rewardNames = redemptionRepository.findAllById(page.getContent().stream()
                        .map(PointTransaction::getRedemptionId).filter(Objects::nonNull).distinct().toList())
                .stream().collect(Collectors.toMap(RewardRedemption::getId, RewardRedemption::getRewardName));

        return PageResponse.from(page.map(t -> {
            OrderSummary order = t.getOrderId() == null ? null : orders.get(t.getOrderId());
            return new PointTransactionResponse(t.getType().name(), t.getPoints(), t.getRemaining(),
                    t.getExpiresAt(), order == null ? null : order.orderNo(),
                    order == null ? null : order.publicId(),
                    t.getRedemptionId() == null ? null : rewardNames.get(t.getRedemptionId()),
                    t.getNote(), t.getCreatedAt());
        }));
    }
}
