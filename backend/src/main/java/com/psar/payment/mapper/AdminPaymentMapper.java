package com.psar.payment.mapper;

import com.psar.common.mapper.CentralMapperConfig;
import com.psar.order.dto.response.OrderSummary;
import com.psar.payment.dto.response.AdminPaymentDetailResponse;
import com.psar.payment.dto.response.AdminPaymentListItemResponse;
import com.psar.payment.dto.response.PaymentEventResponse;
import com.psar.payment.entity.Payment;
import com.psar.payment.entity.PaymentEvent;
import com.psar.subscription.dto.response.SubscriptionSummary;
import com.psar.user.dto.response.UserSummary;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import java.util.List;

/** Admin payment screens. Exactly one of {@code order} / {@code subscription} is set (by the payment's type). */
@Mapper(config = CentralMapperConfig.class)
public interface AdminPaymentMapper {

    @Mapping(target = "publicId", source = "payment.publicId")
    @Mapping(target = "status", source = "payment.status")
    @Mapping(target = "createdAt", source = "payment.createdAt")
    @Mapping(target = "orderPublicId", source = "order.publicId")
    @Mapping(target = "orderNo", source = "order.orderNo")
    @Mapping(target = "paymentType", source = "payment.paymentType")
    @Mapping(target = "subscriptionPublicId", source = "subscription.publicId")
    AdminPaymentListItemResponse toListItem(Payment payment, OrderSummary order, SubscriptionSummary subscription);

    @Mapping(target = "publicId", source = "payment.publicId")
    @Mapping(target = "status", source = "payment.status")
    @Mapping(target = "createdAt", source = "payment.createdAt")
    @Mapping(target = "orderPublicId", source = "order.publicId")
    @Mapping(target = "orderNo", source = "order.orderNo")
    @Mapping(target = "orderStatus", source = "order.status")
    @Mapping(target = "refundedBy", source = "refundedBy")
    @Mapping(target = "paymentType", source = "payment.paymentType")
    @Mapping(target = "subscriptionPublicId", source = "subscription.publicId")
    AdminPaymentDetailResponse toDetail(Payment payment, OrderSummary order, SubscriptionSummary subscription,
                                        UserSummary refundedBy, List<PaymentEventResponse> events);

    PaymentEventResponse toEvent(PaymentEvent event);
}
