package com.psar.subscription.service;

import com.psar.notification.entity.Notification;
import com.psar.notification.entity.NotificationType;
import com.psar.payment.entity.Payment;
import com.psar.payment.entity.PaymentEventSource;
import com.psar.payment.entity.PaymentOutcome;
import com.psar.payment.entity.PaymentStatus;
import com.psar.payment.gateway.GatewayPayment;
import com.psar.payment.service.PaymentService;
import com.psar.payment.service.bakong.FakeBakongClient;
import com.psar.payment.service.confirm.PaymentConfirmation;
import com.psar.payment.service.confirm.PaymentProcessor;
import com.psar.subscription.entity.SubscriptionStatus;
import com.psar.subscription.entity.UserSubscription;
import com.psar.subscription.repository.UserSubscriptionRepository;
import com.psar.support.IntegrationTest;
import com.psar.support.OrderFixtures;
import com.psar.support.SubscriptionFixtures;
import com.psar.support.SystemFixtures;
import com.psar.user.entity.Role;
import com.psar.user.entity.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class SubscriptionActivationTest extends IntegrationTest {

    @Autowired
    private SubscriptionFixtures subscriptions;

    @Autowired
    private OrderFixtures orders;

    @Autowired
    private SystemFixtures system;

    @Autowired
    private SubscriptionActivation activation;

    @Autowired
    private MembershipService membershipService;

    @Autowired
    private UserSubscriptionRepository subscriptionRepository;

    @Autowired
    private PaymentService paymentService;

    @Autowired
    private PaymentProcessor processor;

    @Autowired
    private FakeBakongClient fakeBakong;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    void activate_notMember_startsNow() {
        User customer = orders.customer();
        UserSubscription period = subscriptions.pending(customer);
        Instant paidAt = now();

        assertThat(confirm(period, paidAt)).isEqualTo(PaymentOutcome.APPLIED);

        UserSubscription active = subscriptions.reload(period);
        assertThat(active.getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(active.getStartDate()).isEqualTo(paidAt);
        assertThat(active.getPaidAt()).isEqualTo(paidAt);
        assertThat(active.getEndDate()).isEqualTo(UserSubscription.endFor(paidAt, 1));
        assertThat(active.getExpiresAt()).isNull();
        assertThat(membershipService.isMember(customer.getId(), clock.instant())).isTrue();

        List<Notification> sent = system.notifications(customer, NotificationType.SUBSCRIPTION_ACTIVATED);
        assertThat(sent).singleElement().satisfies(n -> {
            assertThat(n.getTitle()).contains("Monthly");
            assertThat(n.getMessage()).contains("member until")
                    .contains(date(active.getEndDate()));
        });
    }

    @Test
    void activate_earlyRenewal_startsAtCurrentEnd() {
        User customer = orders.customer();
        UserSubscription current = subscriptions.member(customer);
        UserSubscription renewal = subscriptions.pending(customer);

        assertThat(confirm(renewal, now())).isEqualTo(PaymentOutcome.APPLIED);

        UserSubscription stacked = subscriptions.reload(renewal);
        assertThat(stacked.getStartDate()).isEqualTo(current.getEndDate());
        assertThat(stacked.getEndDate()).isEqualTo(UserSubscription.endFor(current.getEndDate(), 1));
        assertThat(membershipService.membership(customer.getId(), clock.instant()).memberUntil())
                .isEqualTo(stacked.getEndDate());
        assertThat(system.notifications(customer, NotificationType.SUBSCRIPTION_ACTIVATED)).singleElement()
                .satisfies(n -> assertThat(n.getMessage())
                        .contains("starts on " + date(current.getEndDate()))
                        .contains("member until " + date(stacked.getEndDate())));
    }

    @Test
    void activate_yearlyAfterMonthly_stacked() {
        User customer = orders.customer();
        UserSubscription current = subscriptions.member(customer);
        Instant secondEnd = UserSubscription.endFor(current.getEndDate(), 1);
        UserSubscription second = subscriptions.member(customer, subscriptions.monthly(), current.getEndDate(),
                secondEnd);
        UserSubscription yearly = subscriptions.pending(customer, subscriptions.yearly());

        assertThat(confirm(yearly, now())).isEqualTo(PaymentOutcome.APPLIED);

        UserSubscription stacked = subscriptions.reload(yearly);
        assertThat(stacked.getStartDate()).isEqualTo(subscriptions.reload(second).getEndDate());
        assertThat(stacked.getEndDate()).isEqualTo(UserSubscription.endFor(secondEnd, 12));
        assertThat(stacked.getPricePaid()).isEqualByComparingTo("49.99");
        // 1 + 1 + 12 months, back to back
        assertThat(membershipService.membership(customer.getId(), clock.instant()).memberUntil())
                .isEqualTo(stacked.getEndDate());
        assertThat(membershipService.membership(customer.getId(), clock.instant()).planName()).isEqualTo("Monthly");
    }

    @Test
    void activate_jan31Monthly_endsFeb28() {
        User customer = orders.customer();
        UserSubscription period = subscriptions.pending(customer);
        Instant jan31 = Instant.parse("2027-01-31T10:15:30Z");

        tx().executeWithoutResult(s -> activation.activate(period.getId(), subscriptions.payment(period).getId(),
                jan31));

        UserSubscription active = subscriptions.reload(period);
        assertThat(active.getStartDate()).isEqualTo(jan31);
        assertThat(active.getEndDate()).isEqualTo(Instant.parse("2027-02-28T10:15:30Z"));
    }

    @Test
    void activate_lateAfterUnpaidCancel_activated() {
        User customer = orders.customer();
        UserSubscription period = subscriptions.pending(customer);
        cancelAsUnpaid(period);
        assertThat(subscriptions.payment(period).getStatus()).isEqualTo(PaymentStatus.CANCELLED);

        assertThat(confirm(period, now())).isEqualTo(PaymentOutcome.APPLIED);

        UserSubscription active = subscriptions.reload(period);
        assertThat(active.getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(active.getCancelledAt()).isNull();
        assertThat(active.getExpiresAt()).isNull();
        assertThat(active.getStartDate()).isNotNull();
        Payment payment = subscriptions.payment(period);
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.SUCCESS);
        assertThat(payment.isRefundRequired()).isFalse();
        assertThat(membershipService.isMember(customer.getId(), clock.instant())).isTrue();
        assertThat(system.notifications(customer, NotificationType.SUBSCRIPTION_ACTIVATED)).hasSize(1);
    }

    @Test
    void activate_twiceSameSubscription_onlyOnce() {
        User customer = orders.customer();
        UserSubscription period = subscriptions.pending(customer);
        assertThat(confirm(period, now())).isEqualTo(PaymentOutcome.APPLIED);
        UserSubscription first = subscriptions.reload(period);

        // the processor stops a second confirmation, and activation itself leaves an ACTIVE period alone
        assertThat(confirm(period, now().plusSeconds(60))).isEqualTo(PaymentOutcome.DUPLICATE);
        tx().executeWithoutResult(s -> activation.activate(period.getId(), subscriptions.payment(period).getId(),
                now().plus(Duration.ofDays(3))));

        UserSubscription after = subscriptions.reload(period);
        assertThat(after.getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(after.getStartDate()).isEqualTo(first.getStartDate());
        assertThat(after.getEndDate()).isEqualTo(first.getEndDate());
        assertThat(system.notifications(customer, NotificationType.SUBSCRIPTION_ACTIVATED)).hasSize(1);
    }

    @Test
    void activate_adminCancelled_leftAlone() {
        User customer = orders.customer();
        User admin = system.user(Role.ADMIN);
        UserSubscription period = subscriptions.member(customer);
        tx().executeWithoutResult(s -> {
            UserSubscription locked = subscriptionRepository.lockById(period.getId()).orElseThrow();
            locked.setStatus(SubscriptionStatus.CANCELLED);
            locked.setCancelledAt(clock.instant());
            locked.setCancelledBy(admin.getId());
            locked.setCancelReason("Refunded");
        });

        tx().executeWithoutResult(s -> activation.activate(period.getId(), subscriptions.payment(period).getId(),
                now()));

        assertThat(subscriptions.reload(period).getStatus()).isEqualTo(SubscriptionStatus.CANCELLED);
        assertThat(membershipService.isMember(customer.getId(), clock.instant())).isFalse();
    }

    /**
     * Two payments of one customer confirmed at the same moment (a purchase cancelled as unpaid but paid late,
     * and the new purchase): both apply, one after the other, back to back. Several rounds, each its own
     * customer, to make the race likely.
     */
    @Test
    void activate_twoOfOneCustomerConcurrently_noOverlap() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 5; round++) {
                User customer = orders.customer();
                UserSubscription late = subscriptions.pending(customer);
                cancelAsUnpaid(late);
                UserSubscription fresh = subscriptions.pending(customer, subscriptions.yearly());
                subscriptions.payAtBakong(late);
                subscriptions.payAtBakong(fresh);
                Instant paidAt = now();

                CountDownLatch start = new CountDownLatch(1);
                List<Future<PaymentOutcome>> outcomes = new ArrayList<>();
                for (UserSubscription period : List.of(late, fresh)) {
                    outcomes.add(pool.submit(() -> {
                        start.await();
                        return confirm(period, paidAt);
                    }));
                }
                start.countDown();
                for (Future<PaymentOutcome> outcome : outcomes) {
                    assertThat(outcome.get(30, TimeUnit.SECONDS)).isEqualTo(PaymentOutcome.APPLIED);
                }

                List<UserSubscription> active = subscriptionRepository.findAll().stream()
                        .filter(s -> s.getUserId().equals(customer.getId()))
                        .filter(s -> s.getStatus() == SubscriptionStatus.ACTIVE)
                        .sorted(Comparator.comparing(UserSubscription::getStartDate))
                        .toList();
                assertThat(active).hasSize(2);
                assertThat(active.get(0).getStartDate()).isEqualTo(paidAt);
                assertThat(active.get(1).getStartDate()).isEqualTo(active.get(0).getEndDate());
                assertThat(system.notifications(customer, NotificationType.SUBSCRIPTION_ACTIVATED)).hasSize(2);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    private void cancelAsUnpaid(UserSubscription period) {
        // what cancelling an unpaid purchase / the unpaid-expiry job does (Agent A)
        tx().executeWithoutResult(s -> {
            UserSubscription locked = subscriptionRepository.lockById(period.getId()).orElseThrow();
            locked.setStatus(SubscriptionStatus.CANCELLED);
            locked.setCancelledAt(clock.instant());
            paymentService.cancelPendingForSubscription(period.getId());
        });
    }

    private PaymentOutcome confirm(UserSubscription period, Instant paidAt) {
        Payment payment = subscriptions.payment(period);
        if (fakeBakong.findPaid(payment.getProviderRef()).isEmpty()) {
            subscriptions.payAtBakong(period);
        }
        GatewayPayment paid = fakeBakong.findPaid(payment.getProviderRef()).orElseThrow();
        return processor.confirm(new PaymentConfirmation(PaymentEventSource.CHECK_JOB, payment.getProvider(),
                payment.getProviderRef(), paid.transactionRef(), paid.amount(), paid.currency(), paidAt, paid.raw(),
                null));
    }

    /** As the notification writes dates (shop time). */
    static String date(Instant instant) {
        return DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH).withZone(ZoneId.of("Asia/Phnom_Penh"))
                .format(instant);
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private TransactionTemplate tx() {
        return new TransactionTemplate(transactionManager);
    }
}
