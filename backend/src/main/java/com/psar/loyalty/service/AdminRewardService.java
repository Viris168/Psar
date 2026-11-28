package com.psar.loyalty.service;

import com.psar.audit.service.AuditEntity;
import com.psar.audit.service.AuditFields;
import com.psar.audit.service.AuditService;
import com.psar.common.exception.BusinessRuleException;
import com.psar.common.exception.NotFoundException;
import com.psar.common.web.PageResponse;
import com.psar.loyalty.dto.request.RewardRequest;
import com.psar.loyalty.dto.response.AdminRewardResponse;
import com.psar.loyalty.dto.response.RewardProductResponse;
import com.psar.loyalty.entity.Reward;
import com.psar.loyalty.entity.RewardType;
import com.psar.loyalty.mapper.RewardMapper;
import com.psar.loyalty.repository.RewardRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Admins' rewards: create, edit, list, deactivate. Editing a reward never changes vouchers already redeemed (they
 * keep a copy). {@code stock} is never saved through the entity: only {@link RewardRepository#setStock} here and
 * the atomic {@code takeOne} when redeeming.
 */
@Service
@RequiredArgsConstructor
public class AdminRewardService {

    static final int MAX_PAGE_SIZE = 100;
    static final int DEFAULT_VOUCHER_VALID_DAYS = 30;
    private static final Set<String> SORTABLE = Set.of("name", "pointsCost", "createdAt");
    private static final Sort DEFAULT_SORT = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

    private final RewardRepository rewardRepository;
    private final RewardMapper rewardMapper;
    private final RewardProducts rewardProducts;
    private final AuditService auditService;

    // ---- reading ---------------------------------------------------------------------------------

    /** All rewards, newest first by default; filters are optional. */
    @Transactional(readOnly = true)
    public PageResponse<AdminRewardResponse> list(Boolean active, RewardType type, String q, Pageable pageable) {
        Specification<Reward> spec = Specification.allOf(
                active == null ? null : (root, query, cb) -> cb.equal(root.get("active"), active),
                type == null ? null : (root, query, cb) -> cb.equal(root.get("rewardType"), type),
                q == null || q.isBlank() ? null : (root, query, cb) -> cb.like(cb.lower(root.get("name")),
                        "%" + q.trim().toLowerCase(Locale.ROOT) + "%"));
        Page<Reward> page = rewardRepository.findAll(spec, safePage(pageable));
        Map<Long, RewardProductResponse> products = rewardProducts.describe(
                page.getContent().stream().map(Reward::getProductId).toList());
        return PageResponse.from(page.map(r -> rewardMapper.toAdminResponse(r, products.get(r.getProductId()))));
    }

    @Transactional(readOnly = true)
    public AdminRewardResponse get(UUID publicId) {
        return toResponse(find(publicId));
    }

    // ---- writing ---------------------------------------------------------------------------------

    @Transactional
    public AdminRewardResponse create(RewardRequest request, Long createdBy) {
        Long productId = validate(request);
        Reward reward = new Reward();
        rewardMapper.updateDetails(request, reward);
        applyTerms(reward, request, productId);
        reward.setStock(request.stock()); // insertable; later changes go through setStock
        reward.setVoucherValidDays(request.voucherValidDays() == null
                ? DEFAULT_VOUCHER_VALID_DAYS : request.voucherValidDays());
        reward.setActive(request.active() == null || request.active());
        reward.setCreatedBy(createdBy);
        reward = rewardRepository.save(reward);
        auditService.recordCreate(AuditEntity.REWARD, reward.getPublicId().toString(), auditFields(reward).toMap());
        return toResponse(reward);
    }

    /** PUT: every field from the request; {@code stock} null = unlimited; null days / active = unchanged. */
    @Transactional
    public AdminRewardResponse update(UUID publicId, RewardRequest request) {
        Reward reward = find(publicId);
        Long productId = validate(request);
        AuditFields before = auditFields(reward);
        rewardMapper.updateDetails(request, reward);
        applyTerms(reward, request, productId);
        if (request.voucherValidDays() != null) {
            reward.setVoucherValidDays(request.voucherValidDays());
        }
        if (request.active() != null) {
            reward.setActive(request.active());
        }
        rewardRepository.save(reward);
        if (!Objects.equals(reward.getStock(), request.stock())) {
            rewardRepository.setStock(reward.getId(), request.stock());
            reward.setStock(request.stock()); // what setStock wrote; the column isn't updatable through JPA
        }
        auditService.recordChanges(AuditEntity.REWARD, publicId.toString(), before, auditFields(reward));
        return toResponse(reward);
    }

    /** Soft: {@code is_active = false} (vouchers already redeemed stay usable). Already inactive → no change. */
    @Transactional
    public void deactivate(UUID publicId) {
        Reward reward = find(publicId);
        if (!reward.isActive()) {
            return;
        }
        AuditFields before = auditFields(reward);
        reward.setActive(false);
        rewardRepository.save(reward);
        auditService.recordChanges(AuditEntity.REWARD, publicId.toString(), before, auditFields(reward));
    }

    // ---- helpers ---------------------------------------------------------------------------------

    /**
     * The rules for each type (422 with one message per field): FREE_PRODUCT needs an existing product and no
     * amount, DISCOUNT_VOUCHER an amount and no product, FREE_DELIVERY neither. Returns the product's internal id.
     */
    private Long validate(RewardRequest r) {
        Map<String, String> errors = new LinkedHashMap<>();
        Long productId = null;
        RewardType type = r.rewardType();
        if (type == RewardType.FREE_PRODUCT) {
            if (r.productId() == null) {
                errors.put("productId", "is required for FREE_PRODUCT");
            } else {
                productId = rewardProducts.idOf(r.productId()).orElse(null);
                if (productId == null) {
                    errors.put("productId", "unknown product: " + r.productId());
                }
            }
        } else if (r.productId() != null) {
            errors.put("productId", "only for FREE_PRODUCT");
        }
        if (type == RewardType.DISCOUNT_VOUCHER) {
            if (r.discountAmount() == null) {
                errors.put("discountAmount", "is required for DISCOUNT_VOUCHER");
            } else if (r.discountAmount().signum() <= 0) {
                errors.put("discountAmount", "must be greater than 0");
            }
        } else if (r.discountAmount() != null) {
            errors.put("discountAmount", "only for DISCOUNT_VOUCHER");
        }
        if (!errors.isEmpty()) {
            throw new BusinessRuleException("Reward is not valid", errors);
        }
        return productId;
    }

    private static void applyTerms(Reward reward, RewardRequest request, Long productId) {
        reward.setRewardType(request.rewardType());
        reward.setProductId(productId);
        reward.setDiscountAmount(request.discountAmount() == null
                ? null : request.discountAmount().setScale(2, RoundingMode.HALF_UP));
    }

    private AdminRewardResponse toResponse(Reward reward) {
        return rewardMapper.toAdminResponse(reward, rewardProducts.describe(reward.getProductId()));
    }

    private static AuditFields auditFields(Reward r) {
        return AuditFields.create().put("name", r.getName()).put("rewardType", r.getRewardType())
                .put("pointsCost", r.getPointsCost()).put("productId", r.getProductId())
                .put("discountAmount", r.getDiscountAmount()).put("stock", r.getStock())
                .put("voucherValidDays", r.getVoucherValidDays()).put("active", r.isActive())
                .put("imageUrl", r.getImageUrl()).put("description", r.getDescription());
    }

    private Reward find(UUID publicId) {
        return rewardRepository.findByPublicId(publicId).orElseThrow(() -> NotFoundException.of("Reward"));
    }

    /** Caps the page size and only allows sorting on known properties (unknown ones would be a 500). */
    private static Pageable safePage(Pageable pageable) {
        Sort sort = Sort.by(pageable.getSort().stream()
                .filter(order -> SORTABLE.contains(order.getProperty()))
                .toList());
        return PageRequest.of(pageable.getPageNumber(), Math.min(pageable.getPageSize(), MAX_PAGE_SIZE),
                sort.isSorted() ? sort.and(Sort.by(Sort.Order.desc("id"))) : DEFAULT_SORT);
    }
}
