package com.psar.subscription.service;

import com.psar.subscription.entity.SubscriptionStatus;
import com.psar.subscription.entity.UserSubscription;
import com.psar.subscription.event.SubscriptionExpiringEvent;
import com.psar.subscription.repository.UserSubscriptionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * One customer's part of the daily expiry job (task/task8.md "Subscription rules / expiry, reminder"), with
 * every row of the customer locked: ended ACTIVE periods → EXPIRED, and the 3-day reminder for the last ACTIVE
 * period, once.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SubscriptionExpiryService {

    /** The reminder goes out when the membership ends within this long. */
    public static final Duration REMINDER_BEFORE = Duration.ofDays(3);

    private final UserSubscriptionRepository subscriptionRepository;
    private final ApplicationEventPublisher events;

    /** What happened to one customer. */
    public record Result(int expired, boolean reminded) {
    }

    /**
     * Expires this customer's ended periods ({@code end_date <= now}) and, if their membership (the last ACTIVE
     * period: nothing stacked after it) ends in {@code (now, now + 3 days]} and they weren't reminded for it,
     * sets {@code reminder_sent_at} and publishes {@link SubscriptionExpiringEvent}. Running it twice changes
     * nothing more.
     */
    @Transactional
    public Result expireAndRemind(Long userId, Instant now) {
        List<UserSubscription> periods = subscriptionRepository.lockAllForUser(userId);
        int expired = 0;
        for (UserSubscription period : periods) {
            if (period.getStatus() == SubscriptionStatus.ACTIVE && !period.getEndDate().isAfter(now)) {
                period.setStatus(SubscriptionStatus.EXPIRED);
                expired++;
            }
        }
        Optional<UserSubscription> last = periods.stream()
                .filter(period -> period.getStatus() == SubscriptionStatus.ACTIVE)
                .max(Comparator.comparing(UserSubscription::getEndDate));
        boolean remind = last.isPresent() && last.get().getReminderSentAt() == null
                && !last.get().getEndDate().isAfter(now.plus(REMINDER_BEFORE));
        if (remind) {
            last.get().setReminderSentAt(now);
        }
        subscriptionRepository.saveAllAndFlush(periods);
        if (remind) {
            events.publishEvent(new SubscriptionExpiringEvent(userId, last.get().getId()));
            log.info("Membership of user {} ends {}: reminder sent", userId, last.get().getEndDate());
        }
        return new Result(expired, remind);
    }
}
