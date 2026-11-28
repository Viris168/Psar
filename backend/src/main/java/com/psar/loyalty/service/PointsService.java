package com.psar.loyalty.service;

import com.psar.common.web.PageResponse;
import com.psar.loyalty.dto.response.MyPointsResponse;
import com.psar.loyalty.dto.response.PointTransactionResponse;
import com.psar.loyalty.entity.PointTransaction;
import com.psar.loyalty.repository.PointTransactionRepository;
import com.psar.user.service.UserPointsService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/** The logged-in customer's own points. */
@Service
@RequiredArgsConstructor
public class PointsService {

    private final PointTransactionRepository transactionRepository;
    private final UserPointsService userPointsService;
    private final PointsHistoryService historyService;
    private final Clock clock;

    @Transactional(readOnly = true)
    public MyPointsResponse myPoints(Long userId) {
        Instant now = clock.instant();
        List<PointTransaction> lots = transactionRepository.findLotsExpiringBetween(userId, now,
                now.plus(Duration.ofDays(MyPointsResponse.SOON_DAYS)));
        List<MyPointsResponse.ExpiringPoints> expiring = lots.stream()
                .map(lot -> new MyPointsResponse.ExpiringPoints(lot.getRemaining(), lot.getExpiresAt()))
                .toList();
        int soon = expiring.stream().mapToInt(MyPointsResponse.ExpiringPoints::points).sum();
        return new MyPointsResponse(userPointsService.balance(userId), soon,
                expiring.isEmpty() ? null : expiring.getFirst().expiresAt(), expiring);
    }

    @Transactional(readOnly = true)
    public PageResponse<PointTransactionResponse> myTransactions(Long userId, Pageable pageable) {
        return historyService.history(userId, pageable);
    }
}
