package com.psar.support;

import com.psar.order.dto.request.ReportRange;
import com.psar.order.entity.OrderStatus;
import com.psar.order.entity.PaymentMethod;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.util.Map;

/** Use inside a rollback-only integration test. Dates are isolated from live-clock tests. */
public record ReportFixtures(long januaryOrder, long februaryOrder) {
    public static final LocalDate JAN = LocalDate.of(2024, 1, 31);
    public static final LocalDate FEB = JAN.plusDays(1);
    public static final ReportRange BOTH = new ReportRange(JAN, FEB);

    public static ReportFixtures seed(OrderFixtures orders, CatalogFixtures catalog, JdbcTemplate jdbc) {
        var customer = orders.customer();
        var address = orders.cityAddress(customer);
        var category = catalog.category("Reports");
        var a = catalog.product(category, "A", "4.00", 4, 2);
        var b = catalog.product(category, "B", "3.50", 12, 2);
        var inactive = catalog.product(category, "Inactive", "1.00", 0, 2);
        jdbc.update("update products set is_active=false where id=?", inactive.getId());

        var jan = orders.order(customer, address, PaymentMethod.CASH_ON_DELIVERY,
                OrderStatus.DELIVERED, Map.of(a, 2, b, 1));
        var feb = orders.order(customer, address, PaymentMethod.KHQR, OrderStatus.DELIVERED, Map.of(b, 2));
        var midnight = new ReportRange(FEB, FEB).start();
        jdbc.update("update order_status_history set created_at=? where order_id=?", midnight.minusMinutes(1), jan.getId());
        jdbc.update("update order_status_history set created_at=? where order_id=?", midnight, feb.getId());
        jdbc.update("update payments set status='SUCCESS' where order_id in (?,?)", jan.getId(), feb.getId());
        jdbc.update("insert into payments(order_id,method,amount,status) values (?, 'KHQR',8,'FAILED')", feb.getId());

        for (var status : new OrderStatus[]{OrderStatus.CANCELLED, OrderStatus.PENDING_PAYMENT, OrderStatus.REFUNDED}) {
            var other = orders.order(customer, address, PaymentMethod.KHQR, status, Map.of(b, 1));
            jdbc.update("update order_status_history set created_at=? where order_id=?", midnight.plusHours(1), other.getId());
            if (status == OrderStatus.REFUNDED) {
                jdbc.update("insert into order_status_history(order_id,status,created_at) values (?,'DELIVERED',?)",
                        other.getId(), midnight);
            }
        }
        return new ReportFixtures(jan.getId(), feb.getId());
    }
}
