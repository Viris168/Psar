package com.psar.subscription.service;

import com.psar.catalog.entity.Product;
import com.psar.order.dto.request.CheckoutRequest;
import com.psar.order.entity.Order;
import com.psar.order.entity.PaymentMethod;
import com.psar.order.repository.OrderRepository;
import com.psar.order.service.checkout.CheckoutService;
import com.psar.payment.entity.Payment;
import com.psar.payment.entity.PaymentEventSource;
import com.psar.payment.entity.PaymentOutcome;
import com.psar.payment.entity.PaymentStatus;
import com.psar.payment.gateway.GatewayPayment;
import com.psar.payment.repository.PaymentRepository;
import com.psar.payment.service.PaymentService;
import com.psar.payment.service.bakong.FakeBakongClient;
import com.psar.payment.service.confirm.PaymentConfirmation;
import com.psar.payment.service.confirm.PaymentProcessor;
import com.psar.subscription.dto.response.Membership;
import com.psar.subscription.entity.SubscriptionPlan;
import com.psar.subscription.entity.SubscriptionStatus;
import com.psar.subscription.entity.UserSubscription;
import com.psar.subscription.repository.UserSubscriptionRepository;
import com.psar.support.CatalogFixtures;
import com.psar.support.IntegrationTest;
import com.psar.support.OrderFixtures;
import com.psar.support.SubscriptionFixtures;
import com.psar.user.entity.Address;
import com.psar.user.entity.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.psar.support.TestAuth.as;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Proves the Step 0 subscription contract: schema and its constraints, payment → activation, membership. */
class Step0SubscriptionSchemaTest extends IntegrationTest {

    @Autowired
    private SubscriptionFixtures subscriptions;

    @Autowired
    private OrderFixtures orders;

    @Autowired
    private CatalogFixtures catalog;

    @Autowired
    private MembershipService membershipService;

    @Autowired
    private UserSubscriptionRepository subscriptionRepository;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private PaymentService paymentService;

    @Autowired
    private PaymentProcessor processor;

    @Autowired
    private FakeBakongClient fakeBakong;

    @Autowired
    private CheckoutService checkoutService;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void seededPlans_monthlyAndYearly() {
        assertThat(subscriptions.monthly().getDurationMonths()).isEqualTo(1);
        assertThat(subscriptions.monthly().getPrice()).isEqualByComparingTo("4.99");
        assertThat(subscriptions.yearly().getDurationMonths()).isEqualTo(12);
        assertThat(subscriptions.yearly().getPrice()).isEqualByComparingTo("49.99");
        assertThat(subscriptions.monthly().isFreeCityDelivery()).isTrue();
    }

    @Test
    void checks_invalidRowsRejected() {
        User customer = orders.customer();
        SubscriptionPlan monthly = subscriptions.monthly();
        Instant now = clock.instant();

        // a plan lasts 1 or 12 months
        assertThatThrownBy(() -> subscriptions.plan(6, "20.00")).isInstanceOf(DataIntegrityViolationException.class);

        // one unpaid purchase per customer
        subscriptions.pending(customer);
        assertThatThrownBy(() -> subscriptions.pending(customer)).isInstanceOf(DataIntegrityViolationException.class);

        // a paid period has dates; periods of one customer never overlap, but may touch
        assertThatThrownBy(() -> subscriptions.period(customer, monthly, SubscriptionStatus.ACTIVE, null, null))
                .isInstanceOf(DataIntegrityViolationException.class);
        Instant end = now.plus(Duration.ofDays(30));
        subscriptions.member(customer, monthly, now, end);
        assertThatThrownBy(() -> subscriptions.period(customer, monthly, SubscriptionStatus.ACTIVE,
                end.minus(Duration.ofDays(1)), end.plus(Duration.ofDays(30))))
                .isInstanceOf(DataIntegrityViolationException.class);
        subscriptions.period(customer, monthly, SubscriptionStatus.ACTIVE, end, end.plus(Duration.ofDays(30)));
        // …another customer's period may overlap, and an ended one doesn't count
        subscriptions.member(orders.customer(), monthly, now, end);
        subscriptions.period(customer, monthly, SubscriptionStatus.EXPIRED, now.minus(Duration.ofDays(10)),
                now.plus(Duration.ofDays(10)));

        // a payment pays exactly one order or one subscription
        UserSubscription other = subscriptions.pending(orders.customer());
        Payment payment = subscriptions.payment(other);
        assertThat(payment.getPaymentType().name()).isEqualTo("SUBSCRIPTION");
        assertThat(payment.getOrderId()).isNull();
        assertThatThrownBy(() -> jdbc.update("update payments set payment_type = 'ORDER' where id = ?",
                payment.getId())).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void createForSubscription_khqrWithBillNumber() {
        User customer = orders.customer();

        UserSubscription period = subscriptions.pending(customer, subscriptions.yearly());

        Payment payment = subscriptions.payment(period);
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(payment.getAmount()).isEqualByComparingTo("49.99");
        assertThat(payment.getProviderRef()).isNotBlank();
        assertThat(payment.getQrString()).contains(period.reference());
        assertThat(paymentService.findForSubscription(period.getId())).hasValueSatisfying(view ->
                assertThat(view.publicId()).isEqualTo(payment.getPublicId()));
        assertThat(period.reference()).matches("SUB-[0-9A-F]{8}");
    }

    @Test
    void confirm_pendingSubscription_activeAndMember() {
        User customer = orders.customer();
        UserSubscription period = subscriptions.pending(customer);
        assertThat(membershipService.isMember(customer.getId(), clock.instant())).isFalse();

        PaymentOutcome outcome = confirm(period);

        assertThat(outcome).isEqualTo(PaymentOutcome.APPLIED);
        UserSubscription paid = subscriptions.reload(period);
        assertThat(paid.getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(paid.getStartDate()).isNotNull();
        assertThat(paid.getEndDate()).isEqualTo(UserSubscription.endFor(paid.getStartDate(), 1));
        assertThat(paid.getPaidAt()).isEqualTo(paid.getStartDate());
        assertThat(subscriptions.payment(period).getStatus()).isEqualTo(PaymentStatus.SUCCESS);
        Membership membership = membershipService.membership(customer.getId(), clock.instant());
        assertThat(membership.member()).isTrue();
        assertThat(membership.planName()).isEqualTo("Monthly");
        assertThat(membership.freeCityDelivery()).isTrue();

        // a second confirmation changes nothing
        assertThat(confirm(period)).isEqualTo(PaymentOutcome.DUPLICATE);
    }

    @Test
    void confirm_earlyRenewal_startsAtCurrentEnd() {
        User customer = orders.customer();
        UserSubscription current = subscriptions.member(customer);
        UserSubscription renewal = subscriptions.pending(customer, subscriptions.yearly());

        assertThat(confirm(renewal)).isEqualTo(PaymentOutcome.APPLIED);

        UserSubscription stacked = subscriptions.reload(renewal);
        assertThat(stacked.getStartDate()).isEqualTo(current.getEndDate());
        assertThat(stacked.getEndDate()).isEqualTo(UserSubscription.endFor(current.getEndDate(), 12));
        Membership membership = membershipService.membership(customer.getId(), clock.instant());
        assertThat(membership.planName()).isEqualTo("Monthly");
        assertThat(membership.memberUntil()).isEqualTo(stacked.getEndDate());
    }

    @Test
    void confirm_afterUnpaidCancelled_appliedNeverLate() {
        User customer = orders.customer();
        UserSubscription period = subscriptions.pending(customer);
        // the 15 minutes passed: the purchase and its payment were cancelled (Agent A's job does this)
        new TransactionTemplate(transactionManager).executeWithoutResult(s -> {
            UserSubscription locked = subscriptionRepository.lockById(period.getId()).orElseThrow();
            locked.setStatus(SubscriptionStatus.CANCELLED);
            locked.setCancelledAt(clock.instant());
            paymentService.cancelPendingForSubscription(period.getId());
        });
        assertThat(subscriptions.payment(period).getStatus()).isEqualTo(PaymentStatus.CANCELLED);

        PaymentOutcome outcome = confirm(period);

        // the money is taken, no refund flagged: Agent B's activation turns the period on
        assertThat(outcome).isEqualTo(PaymentOutcome.APPLIED);
        Payment payment = subscriptions.payment(period);
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.SUCCESS);
        assertThat(payment.isRefundRequired()).isFalse();
    }

    @Test
    void flagRefundForSubscription_paidOnly() {
        User customer = orders.customer();
        UserSubscription paid = subscriptions.member(customer);
        UserSubscription unpaid = subscriptions.pending(orders.customer());
        TransactionTemplate tx = new TransactionTemplate(transactionManager);

        Optional<UUID> flagged = tx.execute(s -> paymentService.flagRefundForSubscription(paid.getId()));
        Optional<UUID> notFlagged = tx.execute(s -> paymentService.flagRefundForSubscription(unpaid.getId()));

        assertThat(flagged).contains(subscriptions.payment(paid).getPublicId());
        assertThat(notFlagged).isEmpty();
        assertThat(subscriptions.payment(paid).isRefundRequired()).isTrue();
        assertThat(subscriptions.payment(unpaid).isRefundRequired()).isFalse();
    }

    @Test
    void membership_byDatesNotJob() {
        Instant now = clock.instant();
        SubscriptionPlan monthly = subscriptions.monthly();

        User none = orders.customer();
        assertThat(membershipService.membership(none.getId(), now)).isEqualTo(Membership.NONE);

        // ended yesterday, still ACTIVE because the expiry job hasn't run: not a member
        User ended = orders.customer();
        subscriptions.member(ended, monthly, now.minus(Duration.ofDays(31)), now.minus(Duration.ofDays(1)));
        assertThat(membershipService.isMember(ended.getId(), now)).isFalse();

        // only a future period: not yet
        User future = orders.customer();
        subscriptions.member(future, monthly, now.plus(Duration.ofDays(1)), now.plus(Duration.ofDays(31)));
        assertThat(membershipService.isMember(future.getId(), now)).isFalse();

        // a plan without free delivery
        User basic = orders.customer();
        subscriptions.member(basic, subscriptions.plan(1, "1.99", false));
        Membership membership = membershipService.membership(basic.getId(), now);
        assertThat(membership.member()).isTrue();
        assertThat(membership.freeCityDelivery()).isFalse();

        assertThat(membershipService.memberIds(now, Pageable.ofSize(100_000)).getContent())
                .contains(basic.getId())
                .doesNotContain(none.getId(), ended.getId(), future.getId());
    }

    @Test
    void checkout_member_memberOrderSnapshotted() {
        Product product = catalog.product(catalog.category("Step0 subscription checkout"), "Tea", "60.00", 10, 0);
        User member = orders.customer();
        subscriptions.member(member);
        User other = orders.customer();

        Order memberOrder = checkout(member, product);
        Order otherOrder = checkout(other, product);

        assertThat(memberOrder.isMemberOrder()).isTrue();
        assertThat(otherOrder.isMemberOrder()).isFalse();
        // Agent C: the member's CITY fee is waived, the other customer pays it
        assertThat(memberOrder.getDeliveryFee()).isEqualByComparingTo("0");
        assertThat(otherOrder.getDeliveryFee()).isPositive();
    }

    @Test
    void adminPayment_subscription_typeAndPublicId() throws Exception {
        User customer = orders.customer();
        UserSubscription period = subscriptions.pending(customer);
        Payment payment = subscriptions.payment(period);

        mockMvc.perform(get("/api/admin/payments/" + payment.getPublicId()).with(as(catalog.manager())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentType").value("SUBSCRIPTION"))
                .andExpect(jsonPath("$.subscriptionPublicId").value(period.getPublicId().toString()))
                .andExpect(jsonPath("$.orderPublicId").doesNotExist());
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

    private Order checkout(User customer, Product product) {
        Address address = orders.cityAddress(customer);
        orders.cart(customer, Map.of(product, 1));
        var response = checkoutService.checkout(customer.getId(),
                new CheckoutRequest(address.getPublicId(), PaymentMethod.CASH_ON_DELIVERY, null, null, null));
        return orderRepository.findByPublicIdAndUserId(response.publicId(), customer.getId()).orElseThrow();
    }
}
