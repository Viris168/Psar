package com.psar.subscription.entity;

import com.psar.common.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

/**
 * One purchase of a plan ("period"), with copies of the plan's name, duration, price and benefit, so editing the
 * plan never changes it. Rules: task/task8.md "Subscription rules". Status changes happen with the row locked
 * ({@code UserSubscriptionRepository.lockById / lockAllForUser}).
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "user_subscriptions")
public class UserSubscription extends BaseEntity {

    @Setter(AccessLevel.NONE)
    @Column(name = "public_id", nullable = false, unique = true, updatable = false)
    private UUID publicId = UUID.randomUUID();

    @Column(name = "user_id", nullable = false, updatable = false)
    private Long userId;

    @Column(name = "plan_id", nullable = false, updatable = false)
    private Long planId;

    @Column(name = "plan_name", nullable = false, length = 100, updatable = false)
    private String planName;

    @Column(name = "duration_months", nullable = false, updatable = false)
    private int durationMonths;

    @Column(name = "price_paid", nullable = false, precision = 12, scale = 2, updatable = false)
    private BigDecimal pricePaid;

    @Column(name = "free_city_delivery", nullable = false, updatable = false)
    private boolean freeCityDelivery;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private SubscriptionStatus status = SubscriptionStatus.PENDING;

    /** PENDING: the payment deadline (now + 15 min). */
    @Column(name = "expires_at")
    private Instant expiresAt;

    /** Set when paid; inclusive. */
    @Column(name = "start_date")
    private Instant startDate;

    /** Set when paid; exclusive (member while {@code start_date <= t < end_date}). */
    @Column(name = "end_date")
    private Instant endDate;

    @Column(name = "paid_at")
    private Instant paidAt;

    @Column(name = "reminder_sent_at")
    private Instant reminderSentAt;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    /** Set only when an admin cancelled a paid period; null for "never paid". */
    @Column(name = "cancelled_by")
    private Long cancelledBy;

    @Column(name = "cancel_reason", length = 500)
    private String cancelReason;

    /** A new PENDING purchase of {@code plan}, its payment due by {@code expiresAt}. */
    public static UserSubscription pending(Long userId, SubscriptionPlan plan, Instant expiresAt) {
        UserSubscription subscription = new UserSubscription();
        subscription.setUserId(userId);
        subscription.setPlanId(plan.getId());
        subscription.setPlanName(plan.getName());
        subscription.setDurationMonths(plan.getDurationMonths());
        subscription.setPricePaid(plan.getPrice());
        subscription.setFreeCityDelivery(plan.isFreeCityDelivery());
        subscription.setExpiresAt(expiresAt);
        return subscription;
    }

    /** The period's end if it starts at {@code start}: {@code durationMonths} calendar months later (UTC). */
    public static Instant endFor(Instant start, int durationMonths) {
        return start.atOffset(ZoneOffset.UTC).plusMonths(durationMonths).toInstant();
    }

    /** KHQR bill number: {@code SUB-} + the first 8 characters of the public id, upper-case. */
    public String reference() {
        return "SUB-" + publicId.toString().substring(0, 8).toUpperCase();
    }
}
