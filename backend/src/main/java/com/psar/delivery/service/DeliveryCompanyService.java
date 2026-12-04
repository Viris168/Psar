package com.psar.delivery.service;

import com.psar.audit.service.AuditEntity;
import com.psar.audit.service.AuditFields;
import com.psar.audit.service.AuditService;
import com.psar.common.exception.BusinessRuleException;
import com.psar.common.exception.NotFoundException;
import com.psar.common.web.PageResponse;
import com.psar.delivery.dto.request.DeliveryCompanyRequest;
import com.psar.delivery.dto.response.DeliveryCompanyResponse;
import com.psar.delivery.dto.response.DeliveryCompanySnapshot;
import com.psar.delivery.entity.DeliveryCompany;
import com.psar.delivery.mapper.DeliveryCompanyMapper;
import com.psar.delivery.repository.DeliveryCompanyRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Delivery companies. Other modules (e.g. user addresses) call this service,
 * never DeliveryCompanyRepository.
 */
@Service
@RequiredArgsConstructor
public class DeliveryCompanyService {

    static final int MAX_PAGE_SIZE = 100;
    private static final Set<String> SORTABLE = Set.of("name", "baseFee", "createdAt");
    private static final Sort DEFAULT_SORT = Sort.by(Sort.Direction.ASC, "name");

    private final DeliveryCompanyRepository deliveryCompanyRepository;
    private final DeliveryCompanyMapper deliveryCompanyMapper;
    private final AuditService auditService;

    /**
     * Used when saving a PROVINCE address: the internal id of an active company, by its public id.
     * Missing and inactive look the same to the caller.
     */
    @Transactional(readOnly = true)
    public Long requireActiveId(UUID publicId) {
        if (publicId == null) {
            throw new BusinessRuleException("Delivery company is not available");
        }
        return deliveryCompanyRepository.findByPublicIdAndActiveTrue(publicId)
                .map(DeliveryCompany::getId)
                .orElseThrow(() -> new BusinessRuleException("Delivery company is not available"));
    }

    /** Public ids by internal id, for showing addresses (inactive companies too); missing ids are left out. */
    @Transactional(readOnly = true)
    public Map<Long, UUID> publicIds(Collection<Long> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return deliveryCompanyRepository.findAllByIdIn(ids).stream()
                .collect(Collectors.toMap(DeliveryCompany::getId, DeliveryCompany::getPublicId));
    }

    /** For checkout and order pages (inactive companies too: old orders still show their company). 404 if missing. */
    @Transactional(readOnly = true)
    public DeliveryCompanySnapshot snapshot(Long id) {
        DeliveryCompany company = deliveryCompanyRepository.findById(id)
                .orElseThrow(() -> NotFoundException.of("Delivery company"));
        return new DeliveryCompanySnapshot(company.getId(), company.getName(), company.getBaseFee(),
                company.getTrackingUrl(), company.isActive());
    }

    /** Customer list: active companies only. */
    @Transactional(readOnly = true)
    public PageResponse<DeliveryCompanyResponse> listActive(Pageable pageable) {
        return PageResponse.from(deliveryCompanyRepository.findAllByActiveTrue(safePage(pageable))
                .map(deliveryCompanyMapper::toResponse));
    }

    /** Admin list: active and inactive. */
    @Transactional(readOnly = true)
    public PageResponse<DeliveryCompanyResponse> listAll(Pageable pageable) {
        return PageResponse.from(deliveryCompanyRepository.findAll(safePage(pageable))
                .map(deliveryCompanyMapper::toResponse));
    }

    @Transactional(readOnly = true)
    public DeliveryCompanyResponse get(UUID publicId) {
        return deliveryCompanyMapper.toResponse(find(publicId));
    }

    @Transactional
    public DeliveryCompanyResponse create(DeliveryCompanyRequest request) {
        DeliveryCompany company = deliveryCompanyRepository.save(deliveryCompanyMapper.toEntity(request));
        auditService.recordCreate(AuditEntity.DELIVERY_COMPANY, company.getPublicId().toString(),
                auditFields(company).toMap());
        return deliveryCompanyMapper.toResponse(company);
    }

    @Transactional
    public DeliveryCompanyResponse update(UUID publicId, DeliveryCompanyRequest request) {
        DeliveryCompany company = find(publicId);
        AuditFields before = auditFields(company);
        deliveryCompanyMapper.update(request, company);
        auditService.recordChanges(AuditEntity.DELIVERY_COMPANY, publicId.toString(), before, auditFields(company));
        return deliveryCompanyMapper.toResponse(deliveryCompanyRepository.save(company));
    }

    /**
     * Soft delete (active = false): addresses keep their FK to the company, so a hard delete would fail.
     * Deleting an already inactive company is a no-op.
     */
    @Transactional
    public void delete(UUID publicId) {
        DeliveryCompany company = find(publicId);
        if (company.isActive()) {
            auditService.recordDelete(AuditEntity.DELIVERY_COMPANY, publicId.toString(),
                    AuditFields.create().put("name", company.getName()).toMap());
        }
        company.setActive(false);
        deliveryCompanyRepository.save(company);
    }

    private static AuditFields auditFields(DeliveryCompany company) {
        return AuditFields.create().put("name", company.getName()).put("logoUrl", company.getLogoUrl())
                .put("phone", company.getPhone()).put("trackingUrl", company.getTrackingUrl())
                .put("baseFee", company.getBaseFee()).put("active", company.isActive());
    }

    private DeliveryCompany find(UUID publicId) {
        return deliveryCompanyRepository.findByPublicId(publicId).orElseThrow(() -> NotFoundException.of("Delivery company"));
    }

    /** Caps the page size and only allows sorting on known properties (unknown ones would be a 500). */
    private static Pageable safePage(Pageable pageable) {
        Sort sort = Sort.by(pageable.getSort().stream()
                .filter(order -> SORTABLE.contains(order.getProperty()))
                .toList());
        return PageRequest.of(pageable.getPageNumber(),
                Math.min(pageable.getPageSize(), MAX_PAGE_SIZE),
                sort.isSorted() ? sort : DEFAULT_SORT);
    }
}
