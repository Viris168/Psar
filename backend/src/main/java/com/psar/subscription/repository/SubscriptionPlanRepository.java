package com.psar.subscription.repository;

import com.psar.subscription.entity.SubscriptionPlan;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SubscriptionPlanRepository extends JpaRepository<SubscriptionPlan, Long> {

    Optional<SubscriptionPlan> findByPublicId(UUID publicId);

    List<SubscriptionPlan> findAllByActiveTrueOrderByDurationMonthsAscPriceAsc();

    boolean existsByNameIgnoreCase(String name);
}
