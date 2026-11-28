package com.psar.support;

import com.psar.payment.entity.Payment;
import com.psar.payment.entity.PaymentMethod;
import com.psar.payment.entity.PaymentProvider;
import com.psar.payment.entity.PaymentStatus;
import com.psar.payment.entity.PaymentType;
import com.psar.payment.repository.PaymentRepository;
import com.psar.payment.service.PaymentService;
import com.psar.payment.service.bakong.FakeBakongClient;
import com.psar.subscription.entity.SubscriptionPlan;
import com.psar.subscription.entity.SubscriptionStatus;
import com.psar.subscription.entity.UserSubscription;
import com.psar.subscription.repository.SubscriptionPlanRepository;
import com.psar.subscription.repository.UserSubscriptionRepository;
import com.psar.user.entity.User;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * Subscription plans, periods and their payments for tests.
 * Available in every IntegrationTest: {@code @Autowired SubscriptionFixtures subscriptions;}
 * <p>
 * The two seeded plans are shared: IntegrationTest puts them back (and deactivates every other plan) after each
 * test. Periods stay: <b>a customer you make a member stays one for every later test</b>, so always use your
 * own customers ({@code orders.customer()}).
 */
@TestComponent
@RequiredArgsConstructor
public class SubscriptionFixtures {

    /** The V8 seed's public ids. */
    public static final UUID MONTHLY = UUID.fromString("00000000-0000-4000-8000-000000000801");
    public static final UUID YEARLY = UUID.fromString("00000000-0000-4000-8000-000000000812");

    private final SubscriptionPlanRepository planRepository;
    private final UserSubscriptionRepository subscriptionRepository;
    private final PaymentRepository paymentRepository;
    private final PaymentService paymentService;
    private final FakeBakongClient fakeBakong;
    private final PlatformTransactionManager transactionManager;
    private final Clock clock;

    // ---- plans -------------------------------------------------------------------------------------

    public SubscriptionPlan monthly() {
        return planRepository.findByPublicId(MONTHLY).orElseThrow();
    }

    public SubscriptionPlan yearly() {
        return planRepository.findByPublicId(YEARLY).orElseThrow();
    }

    /** A new active plan with free city delivery. */
    public SubscriptionPlan plan(int months, String price) {
        return plan(months, price, true);
    }

    public SubscriptionPlan plan(int months, String price, boolean freeCityDelivery) {
        SubscriptionPlan plan = new SubscriptionPlan();
        plan.setName("Plan " + shortId());
        plan.setDurationMonths(months);
        plan.setPrice(new BigDecimal(price));
        plan.setFreeCityDelivery(freeCityDelivery);
        return planRepository.save(plan);
    }

    // ---- periods -----------------------------------------------------------------------------------

    /** A member now: a Monthly period that started a day ago, with its SUCCESS payment. */
    public UserSubscription member(User customer) {
        return member(customer, monthly());
    }

    /** A member now on {@code plan}: started a day ago, {@code plan}'s length. */
    public UserSubscription member(User customer, SubscriptionPlan plan) {
        Instant start = clock.instant().minus(Duration.ofDays(1));
        return member(customer, plan, start, UserSubscription.endFor(start, plan.getDurationMonths()));
    }

    /** An ACTIVE (paid) period from {@code start} to {@code end} (either may be in the past or the future). */
    public UserSubscription member(User customer, SubscriptionPlan plan, Instant start, Instant end) {
        UserSubscription period = period(customer, plan, SubscriptionStatus.ACTIVE, start, end);
        paidPayment(period);
        return period;
    }

    /**
     * Any row, saved as given: ACTIVE / EXPIRED need {@code start} and {@code end} (paid at {@code start});
     * PENDING gets {@code expires_at} = now + 15 min and no dates. No payment (see {@link #member}).
     */
    public UserSubscription period(User customer, SubscriptionPlan plan, SubscriptionStatus status, Instant start,
                                   Instant end) {
        UserSubscription period = UserSubscription.pending(customer.getId(), plan,
                status == SubscriptionStatus.PENDING ? clock.instant().plus(Duration.ofMinutes(15)) : null);
        period.setStatus(status);
        period.setStartDate(micros(start));
        period.setEndDate(micros(end));
        if (status == SubscriptionStatus.ACTIVE || status == SubscriptionStatus.EXPIRED) {
            period.setPaidAt(micros(start));
        }
        if (status == SubscriptionStatus.CANCELLED) {
            period.setCancelledAt(clock.instant());
        }
        return subscriptionRepository.saveAndFlush(period);
    }

    /** An unpaid Monthly purchase, as buying makes it: PENDING, its real KHQR payment due in 15 minutes. */
    public UserSubscription pending(User customer) {
        return pending(customer, monthly());
    }

    public UserSubscription pending(User customer, SubscriptionPlan plan) {
        return tx().execute(s -> {
            UserSubscription period = subscriptionRepository.saveAndFlush(UserSubscription.pending(customer.getId(),
                    plan, clock.instant().plus(Duration.ofMinutes(15))));
            paymentService.createForSubscription(period.getId(), period.reference(), period.getPricePaid(),
                    period.getExpiresAt());
            return period;
        });
    }

    public Payment payment(UserSubscription period) {
        return paymentRepository.findByUserSubscriptionId(period.getId()).orElseThrow();
    }

    /** The customer pays the full amount: the fake Bakong now reports it paid. Returns the bank reference. */
    public String payAtBakong(UserSubscription period) {
        Payment payment = payment(period);
        return fakeBakong.markPaid(payment.getProviderRef(), payment.getAmount(), payment.getCurrency());
    }

    /** Reloaded, with its current status and dates. */
    public UserSubscription reload(UserSubscription period) {
        return subscriptionRepository.findById(period.getId()).orElseThrow();
    }

    private void paidPayment(UserSubscription period) {
        String md5 = shortId() + shortId() + shortId() + shortId();
        Payment payment = new Payment();
        payment.setPaymentType(PaymentType.SUBSCRIPTION);
        payment.setUserSubscriptionId(period.getId());
        payment.setMethod(PaymentMethod.KHQR);
        payment.setAmount(period.getPricePaid());
        payment.setProvider(PaymentProvider.BAKONG_KHQR);
        payment.setProviderRef(md5);
        payment.setQrMd5(md5);
        payment.setTransactionRef("TEST-" + md5);
        payment.setStatus(PaymentStatus.SUCCESS);
        payment.setPaidAt(period.getPaidAt());
        payment.setExpiresAt(period.getStartDate().plus(Duration.ofMinutes(15)));
        paymentRepository.save(payment);
    }

    /** What PostgreSQL keeps, so a saved entity equals the reloaded one. */
    private static Instant micros(Instant instant) {
        return instant == null ? null : instant.truncatedTo(ChronoUnit.MICROS);
    }

    private TransactionTemplate tx() {
        return new TransactionTemplate(transactionManager);
    }

    private static String shortId() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    }
}
