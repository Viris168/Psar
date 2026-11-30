package com.psar.subscription.job;

import com.psar.notification.entity.Notification;
import com.psar.notification.entity.NotificationType;
import com.psar.subscription.dto.response.Membership;
import com.psar.subscription.entity.SubscriptionPlan;
import com.psar.subscription.entity.SubscriptionStatus;
import com.psar.subscription.entity.UserSubscription;
import com.psar.subscription.service.MembershipService;
import com.psar.support.IntegrationTest;
import com.psar.support.OrderFixtures;
import com.psar.support.SubscriptionFixtures;
import com.psar.support.SystemFixtures;
import com.psar.user.entity.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

class SubscriptionExpiryJobTest extends IntegrationTest {

    @Autowired
    private SubscriptionExpiryJob job;

    @Autowired
    private SubscriptionFixtures subscriptions;

    @Autowired
    private OrderFixtures orders;

    @Autowired
    private SystemFixtures system;

    @Autowired
    private MembershipService membershipService;

    @Test
    void expiryJob_endedOnly_expired() {
        Instant now = clock.instant();
        SubscriptionPlan monthly = subscriptions.monthly();
        User renewed = orders.customer();
        UserSubscription ended = subscriptions.member(renewed, monthly, now.minus(Duration.ofDays(31)),
                now.minus(Duration.ofHours(1)));
        UserSubscription current = subscriptions.member(renewed, monthly, now.minus(Duration.ofHours(1)),
                now.plus(Duration.ofDays(30)));
        User other = orders.customer();
        UserSubscription otherCurrent = subscriptions.member(other);
        UserSubscription pending = subscriptions.pending(other);

        assertThat(job.expireAndRemind().expired()).isGreaterThanOrEqualTo(1);

        assertThat(subscriptions.reload(ended).getStatus()).isEqualTo(SubscriptionStatus.EXPIRED);
        assertThat(subscriptions.reload(current).getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(subscriptions.reload(otherCurrent).getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(subscriptions.reload(pending).getStatus()).isEqualTo(SubscriptionStatus.PENDING);
        assertThat(membershipService.isMember(renewed.getId(), now)).isTrue();

        // idempotent
        job.expireAndRemind();
        assertThat(subscriptions.reload(ended).getStatus()).isEqualTo(SubscriptionStatus.EXPIRED);
        assertThat(subscriptions.reload(current).getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);

        // end_date is exclusive: exactly at the end the period expires
        clock.advance(Duration.between(clock.instant(), current.getEndDate()));
        job.expireAndRemind();
        assertThat(subscriptions.reload(current).getStatus()).isEqualTo(SubscriptionStatus.EXPIRED);
    }

    @Test
    void membership_endedButJobNotRun_notMember() {
        Instant now = clock.instant();
        User customer = orders.customer();
        UserSubscription period = subscriptions.member(customer, subscriptions.monthly(),
                now.minus(Duration.ofDays(30)), now.minus(Duration.ofMinutes(1)));

        assertThat(subscriptions.reload(period).getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(membershipService.isMember(customer.getId(), now)).isFalse();
        assertThat(membershipService.membership(customer.getId(), now)).isEqualTo(Membership.NONE);

        job.expireAndRemind();

        assertThat(subscriptions.reload(period).getStatus()).isEqualTo(SubscriptionStatus.EXPIRED);
        assertThat(membershipService.isMember(customer.getId(), now)).isFalse();
        // an ended period gets no "ends soon" reminder
        assertThat(system.notifications(customer, NotificationType.SUBSCRIPTION_EXPIRING)).isEmpty();
    }

    @Test
    void reminder_threeDaysBefore_onceOnly() {
        Instant now = clock.instant();
        SubscriptionPlan monthly = subscriptions.monthly();
        User soon = orders.customer();
        UserSubscription soonPeriod = subscriptions.member(soon, monthly, now.minus(Duration.ofDays(28)),
                now.plus(Duration.ofDays(2)));
        User later = orders.customer();
        UserSubscription laterPeriod = subscriptions.member(later, monthly, now.minus(Duration.ofDays(26)),
                now.plus(Duration.ofDays(4)));

        job.expireAndRemind();

        List<Notification> sent = system.notifications(soon, NotificationType.SUBSCRIPTION_EXPIRING);
        assertThat(sent).singleElement().satisfies(n -> {
            assertThat(n.getMessage()).contains("Monthly").contains("Buy again to keep your benefits");
            assertThat(n.getTitle()).contains(date(soonPeriod.getEndDate()));
            assertThat(n.getLink()).isEqualTo("/account/membership");
        });
        assertThat(subscriptions.reload(soonPeriod).getReminderSentAt()).isAfterOrEqualTo(now.truncatedTo(ChronoUnit.MICROS));
        assertThat(system.notifications(later, NotificationType.SUBSCRIPTION_EXPIRING)).isEmpty();
        assertThat(subscriptions.reload(laterPeriod).getReminderSentAt()).isNull();

        // the next days: the other customer's turn; nobody gets a second one, also after the end
        clock.advance(Duration.ofDays(1).plusHours(1));
        job.expireAndRemind();
        clock.advance(Duration.ofDays(1));
        job.expireAndRemind();
        assertThat(system.notifications(soon, NotificationType.SUBSCRIPTION_EXPIRING)).hasSize(1);
        assertThat(system.notifications(later, NotificationType.SUBSCRIPTION_EXPIRING)).hasSize(1);
        assertThat(subscriptions.reload(soonPeriod).getStatus()).isEqualTo(SubscriptionStatus.EXPIRED);
        clock.advance(Duration.ofDays(3));
        job.expireAndRemind();
        assertThat(system.notifications(later, NotificationType.SUBSCRIPTION_EXPIRING)).hasSize(1);
        assertThat(subscriptions.reload(laterPeriod).getStatus()).isEqualTo(SubscriptionStatus.EXPIRED);
    }

    @Test
    void reminder_stackedPeriodAfter_notSent() {
        Instant now = clock.instant();
        SubscriptionPlan monthly = subscriptions.monthly();
        User customer = orders.customer();
        Instant currentEnd = now.plus(Duration.ofDays(2));
        UserSubscription current = subscriptions.member(customer, monthly, now.minus(Duration.ofDays(28)),
                currentEnd);
        UserSubscription renewal = subscriptions.member(customer, monthly, currentEnd,
                UserSubscription.endFor(currentEnd, 1));

        job.expireAndRemind();

        assertThat(system.notifications(customer, NotificationType.SUBSCRIPTION_EXPIRING)).isEmpty();
        assertThat(subscriptions.reload(current).getReminderSentAt()).isNull();
        assertThat(subscriptions.reload(renewal).getReminderSentAt()).isNull();

        // the renewal is the membership's end: its reminder comes 3 days before it ends
        clock.advance(Duration.between(now, renewal.getEndDate()).minus(Duration.ofDays(2)));
        job.expireAndRemind();
        assertThat(subscriptions.reload(current).getStatus()).isEqualTo(SubscriptionStatus.EXPIRED);
        assertThat(system.notifications(customer, NotificationType.SUBSCRIPTION_EXPIRING)).singleElement()
                .satisfies(n -> assertThat(n.getTitle()).contains(date(renewal.getEndDate())));
        assertThat(subscriptions.reload(renewal).getReminderSentAt()).isNotNull();
    }

    private static String date(Instant instant) {
        return DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH).withZone(ZoneId.of("Asia/Phnom_Penh"))
                .format(instant);
    }
}
