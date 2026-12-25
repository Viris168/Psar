package com.psar.notification.service;

import com.psar.messaging.jobs.QueuedJobs;
import com.psar.user.service.UserDirectoryService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.util.Set;

@QueuedJobs
@RequiredArgsConstructor
@Transactional
public class JobReminders {
    private static final ZoneId SHOP = ZoneId.of("Asia/Phnom_Penh");
    private final Clock clock;
    private final JdbcTemplate jdbc;
    private final UserDirectoryService users;
    private final NotificationDeliveryService deliveries;
    private final TelegramSettings telegram;
    @Value("${app.jobs.city-overdue:PT24H}") private Duration cityOverdue;
    @Value("${app.jobs.province-overdue:PT72H}") private Duration provinceOverdue;

    public void stock(long productId) {
        jdbc.query("""
                select name,quantity,min_stock from products where id=? and is_active and quantity <= min_stock
                """, rs -> {
            String key = "stock.low:" + productId + ":" + clock.instant().atZone(SHOP).toLocalDate();
            String text = "%s has %d left (minimum %d).".formatted(rs.getString(1), rs.getInt(2), rs.getInt(3));
            for (long id : users.activeUserIdsWithRoles(Set.of("ADMIN", "MANAGER"))) {
                notifyOnce(id, key, "LOW_STOCK", "Low stock", text, "/admin/inventory/low-stock");
            }
        }, productId);
    }

    public void cart(long cartId) {
        jdbc.query("""
                select c.user_id,c.last_activity_at from carts c join users u on c.user_id=u.id
                where c.id=? and u.is_active and u.role='CUSTOMER' and c.last_activity_at <= ?
                  and exists(select 1 from cart_items where cart_id=c.id) for update of c
                """, rs -> {
            String key = "cart:" + cartId + ":" + rs.getTimestamp(2).toInstant();
            notifyOnce(rs.getLong(1), key, "CART_ABANDONED", "Still shopping?",
                    "You have items in your cart. Review them when you're ready.", "/cart");
        }, cartId, clock.instant().minus(Duration.ofHours(24)).atOffset(ZoneOffset.UTC));
    }

    public void overdue(long orderId) {
        jdbc.query("""
                select o.public_id,o.order_no,o.delivery_type,h.id,h.created_at from orders o
                join order_status_history h on h.order_id=o.id and h.status=o.status
                where o.id=? and o.status in ('OUT_FOR_DELIVERY','HANDED_TO_COURIER')
                order by h.id desc limit 1 for update of o
                """, rs -> {
            Duration threshold = "CITY".equals(rs.getString(3)) ? cityOverdue : provinceOverdue;
            if (rs.getTimestamp(5).toInstant().plus(threshold).isAfter(clock.instant())) return;
            String text = "Please check delivery for order " + rs.getString(2) + ".";
            for (long id : users.activeUserIdsWithRoles(Set.of("ADMIN", "MANAGER", "STAFF"))) {
                notifyOnce(id, "delivery:" + rs.getLong(4), "DELIVERY_OVERDUE",
                        "Delivery overdue", text, "/admin/orders/" + rs.getString(1));
            }
        }, orderId);
    }

    /** Orders are denominated in USD, independently of their settlement currency. */
    public void summary(Instant end) {
        var start = end.minus(Duration.ofDays(1)).atOffset(ZoneOffset.UTC);
        var cutoff = end.atOffset(ZoneOffset.UTC);
        String day = end.atZone(SHOP).toLocalDate().toString();
        String text = jdbc.queryForObject("""
                select (select count(*) from orders where created_at >= ? and created_at < ?),
                       count(*) filter (where h.status='DELIVERED'), count(*) filter (where h.status='CANCELLED'),
                       coalesce(sum(o.total_amount) filter (where h.status='DELIVERED'),0)
                from order_status_history h join orders o on h.order_id=o.id
                where h.created_at >= ? and h.created_at < ?
                """, (rs, row) -> "24 hours ending %s 21:00 Phnom Penh. Placed %d, delivered %d, cancelled %d. Delivered USD %s."
                        .formatted(day, rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getBigDecimal(4).toPlainString()),
                start, cutoff, start, cutoff);
        for (long id : users.activeUserIdsWithRoles(Set.of("ADMIN"))) {
            String key = "summary:" + day;
            Long notification = notifyOnce(id, key, "DAILY_SUMMARY", "Daily summary", text, null);
            if (notification != null && telegram.configured(id)) {
                deliveries.requestTelegram(notification, key);
            }
        }
    }

    /** Same unique recipient/channel claim as event-driven notifications. Return ID for Telegram handoff. */
    private Long notifyOnce(long user, String key, String type, String title, String body, String link) {
        int claimed = jdbc.update("""
                insert into notification_deliveries(user_id,delivery_key,channel) values (?,?,'APP')
                on conflict do nothing
                """, user, key);
        if (claimed == 0) return null;
        var now = clock.instant().atOffset(ZoneOffset.UTC);
        Long id = jdbc.queryForObject("""
                insert into notifications(user_id,type,title,message,link,created_at) values (?,?,?,?,?,?) returning id
                """, Long.class, user, type, title, body, link, now);
        jdbc.update("""
                update notification_deliveries set notification_id=?,status='SENT',updated_at=?
                where user_id=? and delivery_key=? and channel='APP'
                """, id, now, user, key);
        return id;
    }
}
