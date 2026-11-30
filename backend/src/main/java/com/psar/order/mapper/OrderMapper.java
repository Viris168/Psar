package com.psar.order.mapper;

import com.psar.common.mapper.CentralMapperConfig;
import com.psar.order.dto.response.AdminOrderDetailResponse;
import com.psar.order.dto.response.AdminOrderListItemResponse;
import com.psar.order.dto.response.AdminOrderTimelineEntryResponse;
import com.psar.order.dto.response.OrderDeliveryResponse;
import com.psar.order.dto.response.OrderDetailResponse;
import com.psar.order.dto.response.OrderItemResponse;
import com.psar.order.dto.response.OrderListItemResponse;
import com.psar.order.dto.response.OrderMoneyResponse;
import com.psar.order.dto.response.OrderTimelineEntryResponse;
import com.psar.order.dto.response.OrderVoucherResponse;
import com.psar.order.entity.DeliveryType;
import com.psar.order.entity.Order;
import com.psar.order.entity.OrderItem;
import com.psar.order.entity.OrderStatusHistory;
import com.psar.loyalty.dto.response.OrderVoucherView;
import com.psar.promotion.dto.response.OrderPromotionView;
import com.psar.user.dto.response.UserSummary;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import java.util.List;

/**
 * Order entity → DTOs. The whole-order responses are assembled in default methods from the generated
 * parts, because they combine the order with data the services load (payment, users, tracking link).
 */
@Mapper(config = CentralMapperConfig.class)
public interface OrderMapper {

    OrderItemResponse toItem(OrderItem item);

    List<OrderItemResponse> toItems(List<OrderItem> items);

    OrderMoneyResponse toMoney(Order order);

    @Mapping(target = "latitude", source = "order.shippingLatitude")
    @Mapping(target = "longitude", source = "order.shippingLongitude")
    @Mapping(target = "landmark", source = "order.shippingLandmark")
    OrderDeliveryResponse toDelivery(Order order, String trackingUrl);

    OrderTimelineEntryResponse toTimelineEntry(OrderStatusHistory row);

    List<OrderTimelineEntryResponse> toTimeline(List<OrderStatusHistory> rows);

    OrderListItemResponse toListItem(Order order);

    @Mapping(target = "status", source = "row.status")
    @Mapping(target = "note", source = "row.note")
    @Mapping(target = "createdAt", source = "row.createdAt")
    @Mapping(target = "changedBy", source = "changedBy")
    AdminOrderTimelineEntryResponse toAdminTimelineEntry(OrderStatusHistory row, UserSummary changedBy);

    @Mapping(target = "createdAt", source = "order.createdAt")
    @Mapping(target = "publicId", source = "order.publicId")
    @Mapping(target = "assignedDriver", source = "assignedDriver")
    AdminOrderListItemResponse toAdminListItem(Order order, UserSummary assignedDriver);

    default OrderDetailResponse toDetail(Order order, String paymentStatus, String trackingUrl,
                                         List<OrderStatusHistory> history, List<OrderPromotionView> promotions,
                                         OrderVoucherView voucher, boolean payable) {
        return new OrderDetailResponse(order.getPublicId(), order.getOrderNo(), order.getStatus().name(),
                order.getPaymentMethod().name(), paymentStatus, order.getExpiresAt(), order.getNote(),
                order.getCreatedAt(), toItems(order.getItems()), toMoney(order), promotions,
                toVoucher(order, voucher), order.isMemberOrder(), freeMemberDelivery(order, promotions, voucher),
                order.getStatus().isCancellableByCustomer(), payable, toDelivery(order, trackingUrl),
                toTimeline(history));
    }

    default AdminOrderDetailResponse toAdminDetail(Order order, String paymentStatus, String trackingUrl,
                                                   UserSummary customer, UserSummary assignedDriver,
                                                   List<AdminOrderTimelineEntryResponse> timeline,
                                                   List<OrderPromotionView> promotions,
                                                   OrderVoucherView voucher) {
        return new AdminOrderDetailResponse(order.getPublicId(), order.getOrderNo(), order.getStatus().name(),
                order.getPaymentMethod().name(), paymentStatus, order.getExpiresAt(), order.getNote(),
                order.getCreatedAt(), customer, assignedDriver, order.getAssignedAt(), toItems(order.getItems()),
                toMoney(order), promotions, toVoucher(order, voucher), order.isMemberOrder(),
                freeMemberDelivery(order, promotions, voucher), toDelivery(order, trackingUrl), timeline);
    }

    /**
     * The fee was waived for the member (task/task8.md "Benefit rules"; nothing extra is stored): a member CITY
     * order with fee 0, unless a FREE_DELIVERY voucher or promotion is what made it 0 (possible only with a plan
     * without free city delivery). A FREE_DELIVERY promotion is the ORDER one that took something off while the
     * order discount stayed 0 (its snapshot is the fee it waived).
     */
    default boolean freeMemberDelivery(Order order, List<OrderPromotionView> promotions, OrderVoucherView voucher) {
        if (!order.isMemberOrder() || order.getDeliveryType() != DeliveryType.CITY
                || order.getDeliveryFee().signum() != 0) {
            return false;
        }
        if (voucher != null && "FREE_DELIVERY".equals(voucher.rewardType())) {
            return false;
        }
        return order.getOrderDiscount().signum() != 0 || promotions.stream()
                .noneMatch(p -> "ORDER".equals(p.level()) && p.discountAmount().signum() > 0);
    }

    /** The voucher with the discount the order snapshotted ({@code rewardDiscount}); null if none was used. */
    default OrderVoucherResponse toVoucher(Order order, OrderVoucherView voucher) {
        return voucher == null ? null : new OrderVoucherResponse(voucher.code(), voucher.rewardName(),
                voucher.rewardType(), order.getRewardDiscount(), voucher.released());
    }
}
