package com.psar.notification.listener;

import com.psar.notification.entity.NotificationType;
import com.psar.notification.service.NotificationService;
import com.psar.subscription.dto.response.SubscriptionNotice;
import com.psar.subscription.event.SubscriptionActivatedEvent;
import com.psar.subscription.event.SubscriptionExpiringEvent;
import com.psar.subscription.service.SubscriptionNoticeService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * Membership events → notifications to the customer, after the change committed, in a new transaction: a
 * failure is logged and never undoes the payment or the job's work. In-process until Phase 9.
 * <ul>
 *   <li>a paid period became ACTIVE → {@code SUBSCRIPTION_ACTIVATED} (plan, member until)</li>
 *   <li>the membership ends within 3 days → {@code SUBSCRIPTION_EXPIRING} (ends at, buy again)</li>
 * </ul>
 */
@Slf4j
@Component
public class SubscriptionNotificationListener {

    static final String LINK = "/account/membership";
    /** Dates as the customer reads them: shop time, e.g. "28 Feb 2027". */
    static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
            .withZone(ZoneId.of("Asia/Phnom_Penh"));

    private final SubscriptionNoticeService noticeService;
    private final NotificationService notificationService;
    private final Clock clock;
    private final TransactionTemplate requiresNew;

    public SubscriptionNotificationListener(SubscriptionNoticeService noticeService,
                                            NotificationService notificationService, Clock clock,
                                            PlatformTransactionManager transactionManager) {
        this.noticeService = noticeService;
        this.notificationService = notificationService;
        this.clock = clock;
        this.requiresNew = new TransactionTemplate(transactionManager);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, condition = "!@notificationMode.enabled()")
    public void onActivated(SubscriptionActivatedEvent event) {
        try {
            requiresNew.executeWithoutResult(status -> notifyActivated(null, event));
        } catch (RuntimeException ex) {
            log.error("Subscription-activated notification failed for subscription {}", event.subscriptionId(), ex);
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, condition = "!@notificationMode.enabled()")
    public void onExpiring(SubscriptionExpiringEvent event) {
        try {
            requiresNew.executeWithoutResult(status -> notifyExpiring(null, event));
        } catch (RuntimeException ex) {
            log.error("Subscription-expiring notification failed for subscription {}", event.subscriptionId(), ex);
        }
    }

    void notifyActivated(String key, SubscriptionActivatedEvent event) {
        SubscriptionNotice notice = noticeService.notice(event.subscriptionId());
        boolean stacked = notice.startDate().isAfter(Instant.now(clock));
        String message = stacked
                ? "Thank you! Your %s plan starts on %s, when your current one ends. You are a member until %s."
                        .formatted(notice.planName(), DATE.format(notice.startDate()), DATE.format(notice.memberUntil()))
                : "Thank you! You are a member until %s: enjoy %s.".formatted(DATE.format(notice.memberUntil()),
                        benefits(notice));
        notificationService.notifyUsersOnce(key, List.of(event.userId()), NotificationType.SUBSCRIPTION_ACTIVATED,
                stacked ? "Membership renewed" : "Your " + notice.planName() + " membership is active",
                message, LINK);
    }

    void notifyExpiring(String key, SubscriptionExpiringEvent event) {
        SubscriptionNotice notice = noticeService.notice(event.subscriptionId());
        notificationService.notifyUsersOnce(key, List.of(event.userId()), NotificationType.SUBSCRIPTION_EXPIRING,
                "Your membership ends on " + DATE.format(notice.endDate()),
                "Your %s membership ends on %s. Buy again to keep your benefits: %s.".formatted(notice.planName(),
                        DATE.format(notice.endDate()), benefits(notice)),
                LINK);
    }

    private static String benefits(SubscriptionNotice notice) {
        return notice.freeCityDelivery()
                ? "free city delivery, member points and members-only promotions"
                : "member points and members-only promotions";
    }
}
