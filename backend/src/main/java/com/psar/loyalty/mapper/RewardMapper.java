package com.psar.loyalty.mapper;

import com.psar.common.mapper.CentralMapperConfig;
import com.psar.loyalty.dto.request.RewardRequest;
import com.psar.loyalty.dto.response.AdminRewardResponse;
import com.psar.loyalty.dto.response.RewardProductResponse;
import com.psar.loyalty.dto.response.RewardResponse;
import com.psar.loyalty.dto.response.VoucherResponse;
import com.psar.loyalty.entity.RedemptionStatus;
import com.psar.loyalty.entity.Reward;
import com.psar.loyalty.entity.RewardRedemption;
import com.psar.order.dto.response.OrderSummary;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;

/**
 * Reward / voucher ↔ DTOs. Internal ids never reach a response: the product is passed in as its public
 * reference, the used order as its number and public id. The type-dependent fields (product, amount), stock,
 * voucher days, active and createdBy are set by AdminRewardService itself.
 */
@Mapper(config = CentralMapperConfig.class)
public interface RewardMapper {

    @Mapping(target = "publicId", source = "reward.publicId")
    @Mapping(target = "name", source = "reward.name")
    @Mapping(target = "product", source = "product")
    AdminRewardResponse toAdminResponse(Reward reward, RewardProductResponse product);

    @Mapping(target = "publicId", source = "reward.publicId")
    @Mapping(target = "name", source = "reward.name")
    @Mapping(target = "product", source = "product")
    @Mapping(target = "inStock", expression = "java(reward.getStock() == null || reward.getStock() > 0)")
    RewardResponse toPublicResponse(Reward reward, RewardProductResponse product);

    @Mapping(target = "publicId", source = "redemption.publicId")
    @Mapping(target = "code", source = "redemption.voucherCode")
    @Mapping(target = "status", source = "status")
    @Mapping(target = "redeemedAt", source = "redemption.createdAt")
    @Mapping(target = "product", source = "product")
    @Mapping(target = "usedOrderNumber", source = "usedOrder.orderNo")
    @Mapping(target = "usedOrderPublicId", source = "usedOrder.publicId")
    VoucherResponse toVoucherResponse(RewardRedemption redemption, RedemptionStatus status,
                                      RewardProductResponse product, OrderSummary usedOrder);

    @Mapping(target = "productId", ignore = true)
    @Mapping(target = "discountAmount", ignore = true)
    @Mapping(target = "stock", ignore = true)
    @Mapping(target = "voucherValidDays", ignore = true)
    @Mapping(target = "active", ignore = true)
    @Mapping(target = "createdBy", ignore = true)
    void updateDetails(RewardRequest request, @MappingTarget Reward reward);
}
