package com.psar.subscription.service;

import com.psar.audit.service.AuditEntity;
import com.psar.audit.service.AuditFields;
import com.psar.audit.service.AuditService;
import com.psar.common.exception.BusinessRuleException;
import com.psar.common.exception.ConflictException;
import com.psar.common.exception.ErrorCode;
import com.psar.common.exception.NotFoundException;
import com.psar.common.web.PageResponse;
import com.psar.payment.service.PaymentService;
import com.psar.subscription.dto.request.AdminCancelSubscriptionRequest;
import com.psar.subscription.dto.response.AdminSubscriptionDetailResponse;
import com.psar.subscription.dto.response.AdminSubscriptionResponse;
import com.psar.subscription.dto.response.AdminUserSubscriptionResponse;
import com.psar.subscription.entity.SubscriptionStatus;
import com.psar.subscription.entity.UserSubscription;
import com.psar.subscription.mapper.AdminSubscriptionMapper;
import com.psar.subscription.repository.UserSubscriptionRepository;
import com.psar.user.dto.response.UserSummary;
import com.psar.user.service.UserLookupService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * ADMIN / MANAGER subscription screens (list, one period with its payment, a customer's membership) and the
 * ADMIN cancel of a paid period (task/task8.md "Subscription rules / admin cancel"), audited.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminSubscriptionService {

    static final int MAX_PAGE_SIZE = 100;
    private static final Set<String> SORTABLE = Set.of("createdAt", "startDate", "endDate", "paidAt", "status");
    private static final Sort DEFAULT_SORT = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

    private final UserSubscriptionRepository subscriptionRepository;
    private final MembershipService membershipService;
    private final PaymentService paymentService;
    private final UserLookupService userLookupService;
    private final AuditService auditService;
    private final AdminSubscriptionMapper mapper;
    private final Clock clock;

    /** All optional; {@code user} is the customer's public id. */
    public record Filter(SubscriptionStatus status, UUID user) {
    }

    @Transactional(readOnly = true)
    public PageResponse<AdminSubscriptionResponse> list(Filter filter, Pageable pageable) {
        Specification<UserSubscription> spec = (root, query, cb) -> cb.conjunction();
        if (filter.status() != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("status"), filter.status()));
        }
        if (filter.user() != null) {
            Optional<Long> userId = userLookupService.idOf(filter.user());
            if (userId.isEmpty()) {
                return PageResponse.from(Page.empty(safePage(pageable)));
            }
            spec = spec.and((root, query, cb) -> cb.equal(root.get("userId"), userId.get()));
        }
        return page(spec, pageable);
    }

    @Transactional(readOnly = true)
    public AdminSubscriptionDetailResponse get(UUID publicId) {
        return detail(subscriptionRepository.findByPublicId(publicId)
                .orElseThrow(() -> NotFoundException.of("Subscription")));
    }

    /** The customer's membership now and their periods (newest first); unknown user → 404. */
    @Transactional(readOnly = true)
    public AdminUserSubscriptionResponse forUser(UUID userPublicId, Pageable pageable) {
        Long userId = userLookupService.idOf(userPublicId).orElseThrow(() -> NotFoundException.of("User"));
        Specification<UserSubscription> spec = (root, query, cb) -> cb.equal(root.get("userId"), userId);
        return new AdminUserSubscriptionResponse(userPublicId, membershipService.membership(userId, clock.instant()),
                page(spec, pageable));
    }

    /**
     * Cancels the customer's <b>latest</b> ACTIVE period (current or stacked; nothing after it, not ended), so
     * later periods never need moving: CANCELLED with when / who / why, its payment flagged
     * {@code refund_required} (returned by hand through the payments screen), one SUBSCRIPTION audit row. If it
     * was the current period the membership ends now (membership is by ACTIVE dates). Blank reason → 422;
     * anything else → 409 SUBSCRIPTION_NOT_CANCELLABLE.
     */
    @Transactional
    public AdminSubscriptionDetailResponse cancel(UUID publicId, AdminCancelSubscriptionRequest request,
                                                  Long actorId) {
        if (!StringUtils.hasText(request.reason())) {
            throw new BusinessRuleException("Cancellation is not valid",
                    Map.of("reason", "is required: say why the period is cancelled"));
        }
        Long userId = subscriptionRepository.findUserIdByPublicId(publicId)
                .orElseThrow(() -> NotFoundException.of("Subscription"));
        // every row of the customer, locked: an activation or the expiry job can't change them meanwhile
        List<UserSubscription> periods = subscriptionRepository.lockAllForUser(userId);
        UserSubscription period = periods.stream().filter(p -> p.getPublicId().equals(publicId)).findFirst()
                .orElseThrow(() -> NotFoundException.of("Subscription"));
        Instant now = clock.instant();
        requireLatestActive(period, periods, now);

        String reason = request.reason().trim();
        period.setStatus(SubscriptionStatus.CANCELLED);
        period.setCancelledAt(now);
        period.setCancelledBy(actorId);
        period.setCancelReason(reason);
        subscriptionRepository.saveAndFlush(period);
        Optional<UUID> refundPayment = paymentService.flagRefundForSubscription(period.getId());
        if (refundPayment.isEmpty()) {
            log.warn("Subscription {} cancelled by an admin but has no SUCCESS payment to refund", publicId);
        }
        auditService.recordChanges(AuditEntity.SUBSCRIPTION, publicId.toString(),
                AuditFields.create().put("status", SubscriptionStatus.ACTIVE).put("cancelReason", null)
                        .put("refundRequired", false),
                AuditFields.create().put("status", SubscriptionStatus.CANCELLED).put("cancelReason", reason)
                        .put("refundRequired", refundPayment.isPresent()));
        return detail(period);
    }

    private static void requireLatestActive(UserSubscription period, List<UserSubscription> periods, Instant now) {
        if (period.getStatus() != SubscriptionStatus.ACTIVE) {
            throw notCancellable("Only a paid, active period can be cancelled (this one is %s)"
                    .formatted(period.getStatus()));
        }
        if (!period.getEndDate().isAfter(now)) {
            throw notCancellable("This period has already ended");
        }
        boolean laterExists = periods.stream().anyMatch(other -> other.getStatus() == SubscriptionStatus.ACTIVE
                && other.getEndDate().isAfter(period.getEndDate()));
        if (laterExists) {
            throw notCancellable("Only the customer's latest period can be cancelled: cancel the one after it first");
        }
    }

    private static ConflictException notCancellable(String message) {
        return new ConflictException(ErrorCode.SUBSCRIPTION_NOT_CANCELLABLE, message);
    }

    private PageResponse<AdminSubscriptionResponse> page(Specification<UserSubscription> spec, Pageable pageable) {
        Page<UserSubscription> page = subscriptionRepository.findAll(spec, safePage(pageable));
        Map<Long, UserSummary> users = userLookupService.summaries(page.getContent().stream()
                .flatMap(s -> Stream.of(s.getUserId(), s.getCancelledBy()))
                .filter(Objects::nonNull)
                .distinct()
                .toList());
        return PageResponse.from(page.map(s -> mapper.toResponse(s, users.get(s.getUserId()),
                s.getCancelledBy() == null ? null : users.get(s.getCancelledBy()))));
    }

    private AdminSubscriptionDetailResponse detail(UserSubscription s) {
        Map<Long, UserSummary> users = userLookupService.summaries(Stream.of(s.getUserId(), s.getCancelledBy())
                .filter(Objects::nonNull).distinct().toList());
        return mapper.toDetail(s, users.get(s.getUserId()),
                s.getCancelledBy() == null ? null : users.get(s.getCancelledBy()),
                paymentService.findForSubscription(s.getId()).orElse(null));
    }

    private static Pageable safePage(Pageable pageable) {
        Sort sort = Sort.by(pageable.getSort().stream()
                .filter(order -> SORTABLE.contains(order.getProperty()))
                .toList());
        return PageRequest.of(pageable.getPageNumber(), Math.min(pageable.getPageSize(), MAX_PAGE_SIZE),
                sort.isSorted() ? sort.and(Sort.by(Sort.Order.desc("id"))) : DEFAULT_SORT);
    }
}
