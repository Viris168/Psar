package com.psar.subscription.service;

import com.psar.audit.service.AuditEntity;
import com.psar.audit.service.AuditFields;
import com.psar.audit.service.AuditService;
import com.psar.common.exception.BusinessRuleException;
import com.psar.common.exception.ConflictException;
import com.psar.common.exception.NotFoundException;
import com.psar.common.web.PageResponse;
import com.psar.subscription.dto.request.SubscriptionPlanRequest;
import com.psar.subscription.dto.response.AdminSubscriptionPlanResponse;
import com.psar.subscription.entity.SubscriptionPlan;
import com.psar.subscription.mapper.SubscriptionPlanMapper;
import com.psar.subscription.repository.SubscriptionPlanRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Admins' subscription plans: list, create, edit, deactivate (audited). Editing a plan never changes a period
 * already bought: periods keep their own copies of name, duration, price and benefit.
 */
@Service
@RequiredArgsConstructor
public class AdminSubscriptionPlanService {

    static final int MAX_PAGE_SIZE = 100;
    private static final Set<Integer> DURATIONS = Set.of(1, 12);
    private static final Set<String> SORTABLE = Set.of("name", "durationMonths", "price", "createdAt");
    private static final Sort DEFAULT_SORT = Sort.by(Sort.Order.asc("durationMonths"), Sort.Order.asc("price"),
            Sort.Order.asc("id"));

    private final SubscriptionPlanRepository planRepository;
    private final SubscriptionPlanMapper planMapper;
    private final AuditService auditService;

    /** All plans (active and inactive), shortest first by default; {@code active} filters. */
    @Transactional(readOnly = true)
    public PageResponse<AdminSubscriptionPlanResponse> list(Boolean active, Pageable pageable) {
        Pageable page = safePage(pageable);
        Page<SubscriptionPlan> plans = active == null
                ? planRepository.findAll(page) : planRepository.findByActive(active, page);
        return PageResponse.from(plans.map(planMapper::toAdminResponse));
    }

    @Transactional(readOnly = true)
    public AdminSubscriptionPlanResponse get(UUID publicId) {
        return planMapper.toAdminResponse(find(publicId));
    }

    @Transactional
    public AdminSubscriptionPlanResponse create(SubscriptionPlanRequest request, Long createdBy) {
        validate(request);
        if (planRepository.existsByNameIgnoreCase(request.name().trim())) {
            throw nameTaken(request.name());
        }
        SubscriptionPlan plan = new SubscriptionPlan();
        apply(plan, request);
        plan.setFreeCityDelivery(request.freeCityDelivery() == null || request.freeCityDelivery());
        plan.setActive(request.active() == null || request.active());
        plan.setCreatedBy(createdBy);
        plan = planRepository.saveAndFlush(plan);
        auditService.recordCreate(AuditEntity.SUBSCRIPTION_PLAN, plan.getPublicId().toString(),
                auditFields(plan).toMap());
        return planMapper.toAdminResponse(plan);
    }

    /** PUT: every field from the request; null {@code freeCityDelivery} / {@code active} = unchanged. */
    @Transactional
    public AdminSubscriptionPlanResponse update(UUID publicId, SubscriptionPlanRequest request) {
        SubscriptionPlan plan = find(publicId);
        validate(request);
        if (planRepository.existsByNameIgnoreCaseAndIdNot(request.name().trim(), plan.getId())) {
            throw nameTaken(request.name());
        }
        AuditFields before = auditFields(plan);
        apply(plan, request);
        if (request.freeCityDelivery() != null) {
            plan.setFreeCityDelivery(request.freeCityDelivery());
        }
        if (request.active() != null) {
            plan.setActive(request.active());
        }
        planRepository.saveAndFlush(plan);
        auditService.recordChanges(AuditEntity.SUBSCRIPTION_PLAN, publicId.toString(), before, auditFields(plan));
        return planMapper.toAdminResponse(plan);
    }

    /** Soft: no longer offered (periods already bought keep running). Already inactive → no change. */
    @Transactional
    public void deactivate(UUID publicId) {
        SubscriptionPlan plan = find(publicId);
        if (!plan.isActive()) {
            return;
        }
        AuditFields before = auditFields(plan);
        plan.setActive(false);
        planRepository.save(plan);
        auditService.recordChanges(AuditEntity.SUBSCRIPTION_PLAN, publicId.toString(), before, auditFields(plan));
    }

    // ---- helpers ---------------------------------------------------------------------------------

    /** 422 with one message per field: a plan lasts 1 or 12 months and costs more than 0. */
    private static void validate(SubscriptionPlanRequest request) {
        Map<String, String> errors = new LinkedHashMap<>();
        if (!DURATIONS.contains(request.durationMonths())) {
            errors.put("durationMonths", "must be 1 or 12");
        }
        if (request.price().signum() <= 0) {
            errors.put("price", "must be greater than 0");
        }
        if (!errors.isEmpty()) {
            throw new BusinessRuleException("Subscription plan is not valid", errors);
        }
    }

    private void apply(SubscriptionPlan plan, SubscriptionPlanRequest request) {
        planMapper.updateDetails(request, plan);
        plan.setName(request.name().trim());
        plan.setPrice(request.price().setScale(2, RoundingMode.HALF_UP));
    }

    private static ConflictException nameTaken(String name) {
        return new ConflictException("A subscription plan named '%s' already exists".formatted(name.trim()));
    }

    private static AuditFields auditFields(SubscriptionPlan p) {
        return AuditFields.create().put("name", p.getName()).put("durationMonths", p.getDurationMonths())
                .put("price", p.getPrice()).put("description", p.getDescription())
                .put("freeCityDelivery", p.isFreeCityDelivery()).put("active", p.isActive());
    }

    private SubscriptionPlan find(UUID publicId) {
        return planRepository.findByPublicId(publicId).orElseThrow(() -> NotFoundException.of("Subscription plan"));
    }

    /** Caps the page size and only allows sorting on known properties (unknown ones would be a 500). */
    private static Pageable safePage(Pageable pageable) {
        Sort sort = Sort.by(pageable.getSort().stream()
                .filter(order -> SORTABLE.contains(order.getProperty()))
                .toList());
        return PageRequest.of(pageable.getPageNumber(), Math.min(pageable.getPageSize(), MAX_PAGE_SIZE),
                sort.isSorted() ? sort.and(Sort.by(Sort.Order.asc("id"))) : DEFAULT_SORT);
    }
}
