package com.psar.order.dto.response;

import com.psar.promotion.dto.response.OrderPromotionView;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The customer's order page: items, money, the promotions it used (as snapshotted at checkout), the reward voucher
 * it used (null if none), delivery snapshot, tracking link and timeline (oldest first).
 * {@code memberOrder}: the customer was a member at checkout (snapshot; member points at delivery).
 * {@code freeMemberDelivery}: the delivery fee was waived because of the membership (a member CITY order with
 * fee 0 that no FREE_DELIVERY promotion or voucher made free).
 * {@code cancellable}: the customer may cancel it now (POST …/cancel); {@code payable}: a KHQR order waiting for a
 * payment that hasn't expired, so "Pay now" (GET …/payment) shows a QR. The UI shows those buttons from these flags.
 */
public record OrderDetailResponse(
        UUID publicId,
        String orderNo,
        String status,
        String paymentMethod,
        String paymentStatus,
        Instant expiresAt,
        String note,
        Instant createdAt,
        List<OrderItemResponse> items,
        OrderMoneyResponse money,
        List<OrderPromotionView> promotions,
        OrderVoucherResponse voucher,
        boolean memberOrder,
        boolean freeMemberDelivery,
        boolean cancellable,
        boolean payable,
        OrderDeliveryResponse delivery,
        List<OrderTimelineEntryResponse> timeline
) {
}
