package com.psar.loyalty.service;

import com.psar.audit.service.AuditEntity;
import com.psar.audit.service.AuditService;
import com.psar.common.exception.BusinessRuleException;
import com.psar.common.exception.NotFoundException;
import com.psar.loyalty.dto.request.PointsAdjustmentRequest;
import com.psar.loyalty.dto.response.AdminUserPointsResponse;
import com.psar.loyalty.dto.response.PointsAdjustmentResponse;
import com.psar.user.service.UserLookupService;
import com.psar.user.service.UserPointsService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Staff view of a customer's points, and admin adjustments (audited). */
@Service
@RequiredArgsConstructor
public class AdminPointsService {

    private final PointsLedger ledger;
    private final PointsHistoryService historyService;
    private final UserLookupService userLookupService;
    private final UserPointsService userPointsService;
    private final AuditService auditService;
    private final Clock clock;

    @Transactional(readOnly = true)
    public AdminUserPointsResponse points(UUID userPublicId, Pageable pageable) {
        Long userId = userId(userPublicId);
        return new AdminUserPointsResponse(userPublicId, userPointsService.balance(userId),
                historyService.history(userId, pageable));
    }

    /**
     * Adds or removes points with a reason: 422 for 0 or a blank note, 409 INSUFFICIENT_POINTS below 0
     * (nothing changes). One ADJUST row and one POINTS_ADJUSTMENT audit row, in one transaction.
     */
    @Transactional
    public PointsAdjustmentResponse adjust(UUID userPublicId, PointsAdjustmentRequest request, Long actorId) {
        Map<String, String> errors = new LinkedHashMap<>();
        if (request.delta() == 0) {
            errors.put("delta", "must not be 0");
        }
        if (!StringUtils.hasText(request.note())) {
            errors.put("note", "is required: say why the points change");
        }
        if (!errors.isEmpty()) {
            throw new BusinessRuleException("Adjustment is not valid", errors);
        }
        Long userId = userId(userPublicId);
        String note = request.note().trim();
        ledger.adjust(userId, request.delta(), note, actorId, clock.instant());
        int balance = userPointsService.balance(userId);

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("delta", request.delta());
        details.put("note", note);
        details.put("balanceAfter", balance);
        auditService.recordCreate(AuditEntity.POINTS_ADJUSTMENT, userPublicId.toString(), details);
        return new PointsAdjustmentResponse(userPublicId, request.delta(), note, balance);
    }

    private Long userId(UUID publicId) {
        return userLookupService.idOf(publicId).orElseThrow(() -> NotFoundException.of("User"));
    }
}
