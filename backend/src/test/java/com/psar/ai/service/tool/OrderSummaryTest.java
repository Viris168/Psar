package com.psar.ai.service.tool;

import com.psar.order.dto.response.OrderTimelineEntryResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class OrderSummaryTest {
    private static final LocalDate DELIVERY = LocalDate.of(2026,12,24);

    @Test void km15UsesKhmerDateAndStatusWhilePreservingOrderNumberAndEnglish() {
        var fact = new StoreTools.OrderFact("ORD-000001","DELIVERED",DELIVERY,Optional.of("SW925 SilkWing Pro"));
        assertThat(fact.summary(true)).isEqualTo("ការបញ្ជាទិញលេខ ORD-000001 បានដឹកជញ្ជូនដល់គោលដៅនៅថ្ងៃទី ២៤ ខែធ្នូ ឆ្នាំ២០២៦។");
        assertThat(fact.summary(false)).isEqualTo("ORD-000001 — DELIVERED · 2026-12-24");
    }

    @ParameterizedTest
    @CsvSource({
            "PENDING_PAYMENT,រង់ចាំការបង់ប្រាក់",
            "CONFIRMED,បានបញ្ជាក់",
            "PAID,បានបង់ប្រាក់",
            "PROCESSING,កំពុងរៀបចំ",
            "OUT_FOR_DELIVERY,កំពុងដឹកជញ្ជូន",
            "HANDED_TO_COURIER,នៅក្រុមហ៊ុនដឹកជញ្ជូន",
            "DELIVERED,បានដឹកជញ្ជូនដល់គោលដៅ",
            "CANCELLED,បានលុបចោល",
            "REFUNDED,បានសងប្រាក់វិញ"
    })
    void summariesWithoutTimelineDoNotInventDates(String status, String expected) {
        assertThat(LocalizedOrderStatus.format("A-12",status,null,true))
                .isEqualTo("ការបញ្ជាទិញលេខ A-12 " + expected + "។");
        assertThat(LocalizedOrderStatus.format("A-12",status,null,false)).isEqualTo("A-12 — " + status);
    }

    @Test void earliestDeliveryUsesPhnomPenhMidnightAndIgnoresOtherEvents() {
        var timeline = List.of(
                new OrderTimelineEntryResponse("CONFIRMED","private",Instant.parse("2024-01-01T08:00:00Z")),
                new OrderTimelineEntryResponse("DELIVERED","late entry",Instant.parse("2024-02-04T08:00:00Z")),
                new OrderTimelineEntryResponse("DELIVERED","original",Instant.parse("2024-01-31T17:00:00Z")),
                new OrderTimelineEntryResponse("DELIVERED","missing time",null));
        var date = LocalizedOrderStatus.deliveryDate(timeline);
        assertThat(date).isEqualTo(LocalDate.of(2024,2,1));
        assertThat(LocalizedOrderStatus.format("ORD-444","DELIVERED",date,true))
                .isEqualTo("ការបញ្ជាទិញលេខ ORD-444 បានដឹកជញ្ជូនដល់គោលដៅនៅថ្ងៃទី ១ ខែកុម្ភៈ ឆ្នាំ២០២៤។");
    }

    @Test void unknownOrMissingEventsAreNeverUsedAsDeliveryDates() {
        assertThat(LocalizedOrderStatus.deliveryDate(null)).isNull();
        assertThat(LocalizedOrderStatus.deliveryDate(List.of())).isNull();
        assertThat(LocalizedOrderStatus.deliveryDate(List.of(
                new OrderTimelineEntryResponse("DELIVERED","private",null),
                new OrderTimelineEntryResponse("OUT_FOR_DELIVERY","private",Instant.EPOCH)))).isNull();
        assertThat(LocalizedOrderStatus.format("ORD-17","OTHER_PRIVATE_STATUS",DELIVERY,true))
                .isEqualTo("ការបញ្ជាទិញលេខ ORD-17 មិនអាចបញ្ជាក់ស្ថានភាពបានទេ។");
        assertThat(LocalizedOrderStatus.format("ORD-17",null,DELIVERY,true))
                .isEqualTo("ការបញ្ជាទិញលេខ ORD-17 មិនអាចបញ្ជាក់ស្ថានភាពបានទេ។");
    }

    @Test void refundedOrderSeparatesCurrentStatusFromDeliveryHistory() {
        assertThat(LocalizedOrderStatus.format("ORD-42","REFUNDED",DELIVERY,true))
                .isEqualTo("ការបញ្ជាទិញលេខ ORD-42 បានសងប្រាក់វិញ។ បានដឹកជញ្ជូនដល់គោលដៅនៅថ្ងៃទី ២៤ ខែធ្នូ ឆ្នាំ២០២៦។");
    }
}
