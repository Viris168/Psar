package com.psar.subscription.mapper;

import com.psar.common.mapper.CentralMapperConfig;
import com.psar.payment.dto.response.CustomerPaymentResponse;
import com.psar.subscription.dto.response.SubscriptionListItemResponse;
import com.psar.subscription.dto.response.SubscriptionResponse;
import com.psar.subscription.entity.UserSubscription;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

/** A customer's own periods → DTOs; never the internal ids, the cancelling admin or the admin's reason. */
@Mapper(config = CentralMapperConfig.class)
public interface MySubscriptionMapper {

    @Mapping(target = "publicId", source = "subscription.publicId")
    @Mapping(target = "status", source = "subscription.status")
    @Mapping(target = "expiresAt", source = "subscription.expiresAt")
    @Mapping(target = "paidAt", source = "subscription.paidAt")
    @Mapping(target = "payment", source = "payment")
    SubscriptionResponse toResponse(UserSubscription subscription, CustomerPaymentResponse payment);

    SubscriptionListItemResponse toListItem(UserSubscription subscription);
}
