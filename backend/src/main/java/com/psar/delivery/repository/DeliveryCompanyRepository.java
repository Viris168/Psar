package com.psar.delivery.repository;

import com.psar.delivery.entity.DeliveryCompany;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DeliveryCompanyRepository extends JpaRepository<DeliveryCompany, Long> {

    Page<DeliveryCompany> findAllByActiveTrue(Pageable pageable);

    Optional<DeliveryCompany> findByIdAndActiveTrue(Long id);

    Optional<DeliveryCompany> findByPublicId(UUID publicId);

    Optional<DeliveryCompany> findByPublicIdAndActiveTrue(UUID publicId);

    List<DeliveryCompany> findAllByIdIn(Collection<Long> ids);
}
