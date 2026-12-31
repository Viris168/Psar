package com.psar.ai.service.tool;

import com.psar.order.dto.request.ReportRange;
import com.psar.order.dto.response.OrderTimelineEntryResponse;

import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DecimalStyle;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/** Presentation of already authorized order facts. No private timeline text is rendered. */
final class LocalizedOrderStatus {
    private LocalizedOrderStatus() {}

    private static final DateTimeFormatter KHMER_DATE = DateTimeFormatter
            .ofPattern("'ថ្ងៃទី 'd' ខែ'MMMM' ឆ្នាំ'uuuu", Locale.forLanguageTag("km-KH"))
            .withDecimalStyle(DecimalStyle.STANDARD.withZeroDigit('០'));

    static LocalDate deliveryDate(List<OrderTimelineEntryResponse> timeline) {
        if (timeline == null) return null;
        return timeline.stream().filter(Objects::nonNull)
                .filter(step -> "DELIVERED".equals(step.status()))
                .map(OrderTimelineEntryResponse::createdAt).filter(Objects::nonNull)
                .min(Instant::compareTo).map(time -> time.atZone(ReportRange.SHOP).toLocalDate())
                .orElse(null);
    }

    static String compactDelivery(String orderNo, LocalDate date) {
        return orderNo + " — បានដឹកដល់" + KHMER_DATE.format(date) + "។";
    }

    static String format(String orderNo, String status, LocalDate deliveredOn, boolean km) {
        if (!km) return orderNo + " — " + status + (deliveredOn == null ? "" : " · " + deliveredOn);
        String label = switch (status) {
            case "PENDING_PAYMENT" -> "រង់ចាំការបង់ប្រាក់";
            case "CONFIRMED" -> "បានបញ្ជាក់";
            case "PAID" -> "បានបង់ប្រាក់";
            case "PROCESSING" -> "កំពុងរៀបចំ";
            case "OUT_FOR_DELIVERY" -> "កំពុងដឹកជញ្ជូន";
            case "HANDED_TO_COURIER" -> "នៅក្រុមហ៊ុនដឹកជញ្ជូន";
            case "DELIVERED" -> "បានដឹកជញ្ជូនដល់គោលដៅ";
            case "CANCELLED" -> "បានលុបចោល";
            case "REFUNDED" -> "បានសងប្រាក់វិញ";
            case null, default -> "មិនអាចបញ្ជាក់ស្ថានភាពបានទេ";
        };
        String summary = "ការបញ្ជាទិញលេខ " + orderNo + " " + label;
        if (deliveredOn != null) {
            if ("DELIVERED".equals(status)) summary += "នៅ" + KHMER_DATE.format(deliveredOn);
            // The recorded date refers to delivery, never to the refund itself.
            if ("REFUNDED".equals(status)) summary += "។ បានដឹកជញ្ជូនដល់គោលដៅនៅ" + KHMER_DATE.format(deliveredOn);
        }
        return summary + "។";
    }
}
