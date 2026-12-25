package com.psar.notification.listener;

import com.psar.messaging.event.DomainEvent;
import com.psar.messaging.event.Route;
import com.psar.messaging.outbox.OutboxPublisher;
import com.psar.notification.entity.NotificationType;
import com.psar.notification.service.NotificationService;
import com.psar.promotion.service.PublicPromotionService;
import com.psar.subscription.service.MembershipService;
import com.psar.user.service.UserDirectoryService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.ZoneOffset;

@Component
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class PromotionBatches {
    private final JdbcTemplate jdbc;
    private final PublicPromotionService promotions;
    private final MembershipService membership;
    private final UserDirectoryService directory;
    private final NotificationService notifications;
    private final OutboxPublisher publisher;
    private final Clock clock;

    @Value("${app.messaging.promotion-page-size:100}")
    private int pageSize;

    private record Batch(long promotionId, String key, long cursor) {}

    public void start(long promotionId) {
        // The promotion service permits one launch per promotion.
        var ids = jdbc.queryForList("""
                INSERT INTO promotion_broadcasts (promotion_id, campaign_key) VALUES (?, ?)
                ON CONFLICT (promotion_id, campaign_key) DO NOTHING RETURNING id
                """, Long.class, promotionId, "promotion:" + promotionId);
        if (!ids.isEmpty()) {
            publisher.publish(new DomainEvent(Route.PROMOTION_LAUNCHED, new DomainEvent.Broadcast(ids.getFirst())));
        }
    }

    public void page(long broadcastId) {
        var batches = jdbc.query("""
                SELECT promotion_id, campaign_key, last_user_id FROM promotion_broadcasts
                WHERE id=? AND completed_at IS NULL FOR UPDATE
                """, (rs, index) -> new Batch(rs.getLong(1), rs.getString(2), rs.getLong(3)), broadcastId);
        if (batches.isEmpty()) {
            return;
        }
        Batch batch = batches.getFirst();
        var now = clock.instant();
        var offer = promotions.announcement(batch.promotionId())
                .filter(p -> p.active() && p.endsAt().isAfter(now));
        if (offer.isEmpty()) {
            finish(broadcastId);
            return;
        }
        var promotion = offer.get();
        int limit = Math.clamp(pageSize, 1, 100);
        var users = directory.activeCustomersAfter(batch.cursor(), limit);
        if (users.isEmpty()) {
            finish(broadcastId);
            return;
        }
        var recipients = promotion.membersOnly() ? membership.memberIds(now, users) : users;
        notifications.notifyUsersOnce(batch.key(), recipients, NotificationType.PROMOTION,
                PromotionNotificationListener.truncate(promotion.name(), 150),
                PromotionNotificationListener.truncate(PromotionNotificationListener.message(promotion), 1000),
                PromotionNotificationListener.LINK);
        jdbc.update("UPDATE promotion_broadcasts SET last_user_id=? WHERE id=?", users.getLast(), broadcastId);
        if (users.size() < limit) {
            finish(broadcastId);
        } else {
            publisher.publish(new DomainEvent(Route.PROMOTION_BATCH, new DomainEvent.Broadcast(broadcastId)));
        }
    }

    private void finish(long id) {
        jdbc.update("UPDATE promotion_broadcasts SET completed_at=? WHERE id=?",
                clock.instant().atOffset(ZoneOffset.UTC), id);
    }
}
