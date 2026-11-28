package com.psar.subscription.mapper;

import com.psar.common.mapper.CentralMapperConfig;
import com.psar.payment.dto.response.PaymentView;
import com.psar.subscription.dto.response.AdminSubscriptionDetailResponse;
import com.psar.subscription.dto.response.AdminSubscriptionResponse;
import com.psar.subscription.dto.response.SubscriptionPaymentResponse;
import com.psar.subscription.entity.UserSubscription;
import com.psar.user.dto.response.UserSummary;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

/**
 * Period → admin DTOs. Users are passed in as {@link UserSummary} (never internal ids); the payment as the
 * payment module's view, without its KHQR string.
 */
@Mapper(config = CentralMapperConfig.class)
public interface AdminSubscriptionMapper {

    @Mapping(target = "publicId", source = "subscription.publicId")
    @Mapping(target = "user", source = "user")
    @Mapping(target = "cancelledBy", source = "canceller")
    AdminSubscriptionResponse toResponse(UserSubscription subscription, UserSummary user, UserSummary canceller);

    @Mapping(target = "publicId", source = "subscription.publicId")
    @Mapping(target = "status", source = "subscription.status")
    @Mapping(target = "expiresAt", source = "subscription.expiresAt")
    @Mapping(target = "paidAt", source = "subscription.paidAt")
    @Mapping(target = "user", source = "user")
    @Mapping(target = "cancelledBy", source = "canceller")
    @Mapping(target = "payment", source = "payment")
    AdminSubscriptionDetailResponse toDetail(UserSubscription subscription, UserSummary user, UserSummary canceller,
                                             PaymentView payment);

    SubscriptionPaymentResponse toPayment(PaymentView payment);
}
