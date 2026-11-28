package com.psar.loyalty.service;

import com.psar.audit.service.AuditEntity;
import com.psar.audit.service.AuditFields;
import com.psar.audit.service.AuditService;
import com.psar.common.exception.ConflictException;
import com.psar.common.exception.NotFoundException;
import com.psar.common.web.PageResponse;
import com.psar.loyalty.dto.request.PointRuleRequest;
import com.psar.loyalty.dto.response.PointRuleResponse;
import com.psar.loyalty.entity.PointRule;
import com.psar.loyalty.mapper.PointRuleMapper;
import com.psar.loyalty.repository.PointRuleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Admin point rules. A rule has no public id: it is identified by its unique {@code minAmount} (e.g. 50.00).
 * Changing a rule only affects orders delivered afterwards (earned points are never recalculated).
 */
@Service
@RequiredArgsConstructor
public class AdminPointRuleService {

    static final int MAX_PAGE_SIZE = 100;
    private static final Sort SORT = Sort.by(Sort.Order.asc("minAmount"));

    private final PointRuleRepository pointRuleRepository;
    private final PointRuleMapper pointRuleMapper;
    private final AuditService auditService;

    /** Every rule (active and not), lowest minimum first. */
    @Transactional(readOnly = true)
    public PageResponse<PointRuleResponse> list(Pageable pageable) {
        Pageable page = PageRequest.of(pageable.getPageNumber(), Math.min(pageable.getPageSize(), MAX_PAGE_SIZE),
                SORT);
        return PageResponse.from(pointRuleRepository.findAll(page).map(pointRuleMapper::toResponse));
    }

    @Transactional
    public PointRuleResponse create(PointRuleRequest request) {
        BigDecimal minAmount = money(request.minAmount());
        if (pointRuleRepository.existsByMinAmount(minAmount)) {
            throw duplicate(minAmount);
        }
        PointRule rule = new PointRule();
        apply(rule, request, minAmount);
        rule = pointRuleRepository.save(rule);
        auditService.recordCreate(AuditEntity.POINT_RULE, key(rule), auditFields(rule).toMap());
        return pointRuleMapper.toResponse(rule);
    }

    /** PUT: every field from the request; may change {@code minAmount} (409 if another rule has it). */
    @Transactional
    public PointRuleResponse update(BigDecimal currentMinAmount, PointRuleRequest request) {
        PointRule rule = find(currentMinAmount);
        BigDecimal minAmount = money(request.minAmount());
        if (pointRuleRepository.existsByMinAmountAndIdNot(minAmount, rule.getId())) {
            throw duplicate(minAmount);
        }
        String before = key(rule);
        AuditFields beforeFields = auditFields(rule);
        apply(rule, request, minAmount);
        pointRuleRepository.save(rule);
        auditService.recordChanges(AuditEntity.POINT_RULE, before, beforeFields, auditFields(rule));
        return pointRuleMapper.toResponse(rule);
    }

    /** Soft: {@code is_active = false}; set active = true with PUT to restore it. Already inactive → no change. */
    @Transactional
    public void deactivate(BigDecimal minAmount) {
        PointRule rule = find(minAmount);
        if (!rule.isActive()) {
            return;
        }
        AuditFields before = auditFields(rule);
        rule.setActive(false);
        pointRuleRepository.save(rule);
        auditService.recordChanges(AuditEntity.POINT_RULE, key(rule), before, auditFields(rule));
    }

    private static void apply(PointRule rule, PointRuleRequest request, BigDecimal minAmount) {
        rule.setMinAmount(minAmount);
        rule.setPoints(request.points());
        rule.setMemberPoints(request.memberPoints());
        if (request.active() != null) {
            rule.setActive(request.active());
        }
    }

    private PointRule find(BigDecimal minAmount) {
        return pointRuleRepository.findByMinAmount(money(minAmount))
                .orElseThrow(() -> NotFoundException.of("Point rule"));
    }

    private static ConflictException duplicate(BigDecimal minAmount) {
        return new ConflictException("A point rule for orders over $" + minAmount.toPlainString()
                + " already exists");
    }

    private static String key(PointRule rule) {
        return rule.getMinAmount().toPlainString();
    }

    private static AuditFields auditFields(PointRule rule) {
        return AuditFields.create().put("minAmount", rule.getMinAmount()).put("points", rule.getPoints())
                .put("memberPoints", rule.getMemberPoints()).put("active", rule.isActive());
    }

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }
}
