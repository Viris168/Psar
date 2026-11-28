package com.psar.subscription.mapper;

import com.psar.common.mapper.CentralMapperConfig;
import com.psar.subscription.dto.request.SubscriptionPlanRequest;
import com.psar.subscription.dto.response.AdminSubscriptionPlanResponse;
import com.psar.subscription.dto.response.SubscriptionPlanResponse;
import com.psar.subscription.entity.SubscriptionPlan;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Plan ↔ DTOs; never the internal id. The price (scale 2), free city delivery, active and createdBy are set by
 * AdminSubscriptionPlanService itself.
 */
@Mapper(config = CentralMapperConfig.class)
public interface SubscriptionPlanMapper {

    @Mapping(target = "pricePerMonth", expression = "java(pricePerMonth(plan))")
    AdminSubscriptionPlanResponse toAdminResponse(SubscriptionPlan plan);

    @Mapping(target = "pricePerMonth", expression = "java(pricePerMonth(plan))")
    SubscriptionPlanResponse toPublicResponse(SubscriptionPlan plan);

    @Mapping(target = "price", ignore = true)
    @Mapping(target = "freeCityDelivery", ignore = true)
    @Mapping(target = "active", ignore = true)
    @Mapping(target = "createdBy", ignore = true)
    void updateDetails(SubscriptionPlanRequest request, @MappingTarget SubscriptionPlan plan);

    /** Price ÷ months, scale 2, HALF_UP (Yearly $49.99 → $4.17). */
    default BigDecimal pricePerMonth(SubscriptionPlan plan) {
        return plan.getPrice().divide(BigDecimal.valueOf(plan.getDurationMonths()), 2, RoundingMode.HALF_UP);
    }
}
