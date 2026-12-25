package com.psar.messaging.jobs;

import com.psar.loyalty.service.PointsLedger;
import com.psar.loyalty.service.RedemptionService;
import com.psar.messaging.event.EventEnvelope;
import com.psar.messaging.event.Route;
import com.psar.messaging.outbox.MessageProcessor;
import com.psar.notification.service.JobReminders;
import com.psar.order.service.orders.OrderWorkflow;
import com.psar.payment.job.PaymentCheckJob;
import com.psar.promotion.service.AdminPromotionService;
import com.psar.subscription.service.SubscriptionExpiryService;
import com.psar.subscription.service.SubscriptionPurchaseService;
import com.psar.user.service.TokenCleanupService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

@QueuedJobs
@RequiredArgsConstructor
public class JobWorker {
    private final Clock clock;
    private final JdbcTemplate jdbc;
    private final MessageProcessor processor;
    private final SubscriptionExpiryService subscriptions;
    private final SubscriptionPurchaseService purchases;
    private final AdminPromotionService promotions;
    private final OrderWorkflow orders;
    private final PointsLedger points;
    private final RedemptionService vouchers;
    private final TokenCleanupService tokens;
    private final JobReminders reminders;
    private final PaymentCheckJob payments;
    private final PaymentBudget budget;

    record Work(long target, Instant slot) {}

    private Optional<Work> pending(EventEnvelope event, boolean lock) {
        return jdbc.query("""
                select target_id,scheduled_at from job_occurrences
                where id=? and job_name=? and completed_at is null
                """ + (lock ? " for update" : ""),
                (rs, n) -> new Work(rs.getLong(1), rs.getTimestamp(2).toInstant()),
                event.aggregateId(), event.routingKey()).stream().findFirst();
    }

    public void handle(EventEnvelope event) {
        var route = Route.forKey(event.routingKey());
        if (route == Route.PAYMENT_CHECK) {
            // Budget and gateway request must finish before entering the transactional consumer.
            pending(event, false).ifPresent(work -> payments.checkIfDue(work.target(),
                    () -> budget.reserve(event.aggregateId())));
        }
        processor.processOnce("jobs." + route.key(), event.eventId(), () -> pending(event, true).ifPresent(work -> {
            var now = clock.instant();
            long target = work.target();
            switch (route) {
                case PAYMENT_CHECK -> { /* already checked outside this transaction */ }
                case SUBSCRIPTION_EXPIRY -> subscriptions.expireAndRemind(target, now);
                case SUBSCRIPTION_UNPAID -> purchases.expireUnpaid(target, now);
                case ORDER_EXPIRY -> orders.expire(target);
                case PROMOTION_SCAN -> promotions.launch(target);
                case LOYALTY_EXPIRY -> {
                    if (target == 0) vouchers.expireOverdue();
                    else points.expire(target, now);
                }
                case TOKEN_CLEANUP -> tokens.cleanup(target, work.slot());
                case CART_SCAN -> reminders.cart(target);
                case DELIVERY_SCAN -> reminders.overdue(target);
                case STOCK_SCAN -> reminders.stock(target);
                case SUMMARY -> reminders.summary(work.slot());
                default -> throw new IllegalArgumentException("Unexpected job route");
            }
            jdbc.update("update job_occurrences set completed_at=? where id=?",
                    now.atOffset(ZoneOffset.UTC), event.aggregateId());
        }));
    }
}
