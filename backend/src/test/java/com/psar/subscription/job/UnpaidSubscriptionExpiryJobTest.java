package com.psar.subscription.job;

import com.psar.payment.entity.Payment;
import com.psar.payment.entity.PaymentEventSource;
import com.psar.payment.entity.PaymentOutcome;
import com.psar.payment.entity.PaymentStatus;
import com.psar.payment.gateway.GatewayPayment;
import com.psar.payment.service.bakong.FakeBakongClient;
import com.psar.payment.service.confirm.PaymentConfirmation;
import com.psar.payment.service.confirm.PaymentProcessor;
import com.psar.subscription.entity.SubscriptionStatus;
import com.psar.subscription.entity.UserSubscription;
import com.psar.subscription.service.SubscriptionLookupService;
import com.psar.subscription.service.SubscriptionPurchaseService;
import com.psar.support.IntegrationTest;
import com.psar.support.OrderFixtures;
import com.psar.support.SubscriptionFixtures;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class UnpaidSubscriptionExpiryJobTest extends IntegrationTest {

    @Autowired
    private UnpaidSubscriptionExpiryJob job;
    @Autowired
    private SubscriptionPurchaseService purchaseService;
    @Autowired
    private SubscriptionLookupService lookupService;
    @Autowired
    private SubscriptionFixtures subscriptions;
    @Autowired
    private OrderFixtures orders;
    @Autowired
    private PaymentProcessor processor;
    @Autowired
    private FakeBakongClient fakeBakong;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void unpaidExpiryJob_pastDeadline_cancelled() {
        UserSubscription overdue = subscriptions.pending(orders.customer());
        clock.advance(Duration.ofMinutes(10));
        UserSubscription fresh = subscriptions.pending(orders.customer());
        UserSubscription paid = subscriptions.pending(orders.customer());
        assertThat(confirm(paid)).isEqualTo(PaymentOutcome.APPLIED);
        clock.advance(Duration.ofMinutes(6)); // overdue is 16 minutes old, fresh 6

        assertThat(job.expireUnpaid()).isGreaterThanOrEqualTo(1);

        UserSubscription cancelled = subscriptions.reload(overdue);
        assertThat(cancelled.getStatus()).isEqualTo(SubscriptionStatus.CANCELLED);
        assertThat(cancelled.getCancelledAt()).isNotNull();
        assertThat(cancelled.getCancelledBy()).isNull();
        assertThat(subscriptions.payment(overdue).getStatus()).isEqualTo(PaymentStatus.CANCELLED);
        assertThat(subscriptions.reload(fresh).getStatus()).isEqualTo(SubscriptionStatus.PENDING);
        assertThat(subscriptions.payment(fresh).getStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(subscriptions.reload(paid).getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(subscriptions.payment(paid).getStatus()).isEqualTo(PaymentStatus.SUCCESS);

        // idempotent: a second run (or a direct call) leaves ours alone
        job.expireUnpaid();
        assertThat(purchaseService.expireUnpaid(overdue.getId(), clock.instant())).isFalse();
        assertThat(subscriptions.reload(fresh).getStatus()).isEqualTo(SubscriptionStatus.PENDING);
    }

    /**
     * The payment is being confirmed (it holds the subscription's lock) when the job reaches the same overdue
     * purchase: the job waits for the lock, then sees the row ACTIVE and leaves it alone.
     */
    @Test
    void unpaidExpiry_vsPayment_paymentWins() throws Exception {
        UserSubscription period = subscriptions.pending(orders.customer());
        Payment payment = subscriptions.payment(period);
        subscriptions.payAtBakong(period);
        GatewayPayment bank = fakeBakong.findPaid(payment.getProviderRef()).orElseThrow();
        clock.advance(Duration.ofMinutes(16)); // past the deadline: the job will try to cancel it
        AtomicReference<CompletableFuture<Boolean>> expiry = new AtomicReference<>();

        PaymentOutcome outcome = new TransactionTemplate(transactionManager).execute(s -> {
            // the confirmation locks the subscription first…
            lookupService.lockForPayment(period.getId());
            // …while the job tries to expire the same purchase: it has to wait for the lock
            expiry.set(CompletableFuture.supplyAsync(() -> purchaseService.expireUnpaid(period.getId(),
                    clock.instant())));
            CompletableFuture.runAsync(this::waitUntilBlockedOnLock).join();
            return processor.confirm(new PaymentConfirmation(PaymentEventSource.CHECK_JOB, payment.getProvider(),
                    payment.getProviderRef(), bank.transactionRef(), bank.amount(), bank.currency(),
                    clock.instant().truncatedTo(ChronoUnit.MICROS), bank.raw(), null));
        });

        assertThat(outcome).isEqualTo(PaymentOutcome.APPLIED);
        assertThat(expiry.get().get(10, TimeUnit.SECONDS)).isFalse();
        UserSubscription after = subscriptions.reload(period);
        assertThat(after.getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(after.getCancelledAt()).isNull();
        assertThat(subscriptions.payment(period).getStatus()).isEqualTo(PaymentStatus.SUCCESS);
    }

    /** On its own connection (pg_stat_activity is a snapshot inside a transaction). */
    private void waitUntilBlockedOnLock() {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            Integer waiting = jdbc.queryForObject("select count(*) from pg_stat_activity "
                    + "where wait_event_type = 'Lock' and datname = current_database()", Integer.class);
            if (waiting != null && waiting > 0) {
                return;
            }
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
        throw new AssertionError("the expiry never waited for the subscription's lock");
    }

    private PaymentOutcome confirm(UserSubscription period) {
        Payment payment = subscriptions.payment(period);
        if (fakeBakong.findPaid(payment.getProviderRef()).isEmpty()) {
            subscriptions.payAtBakong(period);
        }
        GatewayPayment paid = fakeBakong.findPaid(payment.getProviderRef()).orElseThrow();
        return processor.confirm(new PaymentConfirmation(PaymentEventSource.CHECK_JOB, payment.getProvider(),
                payment.getProviderRef(), paid.transactionRef(), paid.amount(), paid.currency(),
                clock.instant().truncatedTo(ChronoUnit.MICROS), paid.raw(), null));
    }
}
