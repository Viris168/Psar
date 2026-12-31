package com.psar.payment.service;

import com.psar.payment.config.PaymentProperties;
import com.psar.payment.dto.response.PaymentView;
import com.psar.payment.entity.Payment;
import com.psar.payment.entity.PaymentMethod;
import com.psar.payment.entity.PaymentStatus;
import com.psar.payment.entity.PaymentType;
import com.psar.payment.gateway.ChargeRequest;
import com.psar.payment.gateway.GatewayCharge;
import com.psar.payment.gateway.PaymentGateway;
import com.psar.payment.gateway.PaymentGateways;
import com.psar.payment.repository.PaymentRepository;
import com.psar.payment.service.bakong.BakongClient;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Payments for the order and subscription modules. Must not depend on their services that write (they depend on
 * this); payment → order / subscription goes through {@code PaymentSucceededEvent} /
 * {@code SubscriptionPaymentSucceededEvent}.
 */
@Service
@RequiredArgsConstructor
public class PaymentService {

    private static final String USD = "USD";
    private static final String KHR = "KHR";

    private final PaymentRepository paymentRepository;
    private final PaymentGateways gateways;
    private final PaymentProperties properties;
    private final BakongClient bakong;

    /**
     * Checkout: the order's payment, PENDING. Gateway methods (KHQR) get their charge here — generated locally,
     * no network call inside the checkout transaction. Cash on delivery has no gateway.
     *
     * @param method the order's payment method name ("KHQR", "CASH_ON_DELIVERY")
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public PaymentView createForOrder(Long orderId, String orderNo, String method, BigDecimal amount,
                                      Instant expiresAt) {
        Payment payment = new Payment();
        payment.setOrderId(orderId);
        return toView(create(payment, orderNo, PaymentMethod.valueOf(method), amount, expiresAt));
    }

    /**
     * Buying a subscription: its KHQR payment, PENDING, generated locally (no network call in the buying
     * transaction).
     *
     * @param reference the KHQR bill number ({@code UserSubscription.reference()}, {@code SUB-…})
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public PaymentView createForSubscription(Long subscriptionId, String reference, BigDecimal amount,
                                             Instant expiresAt) {
        Payment payment = new Payment();
        payment.setPaymentType(PaymentType.SUBSCRIPTION);
        payment.setUserSubscriptionId(subscriptionId);
        return toView(create(payment, reference, PaymentMethod.KHQR, amount, expiresAt));
    }

    private Payment create(Payment payment, String reference, PaymentMethod method, BigDecimal amount,
                           Instant expiresAt) {
        payment.setMethod(method);
        payment.setAmount(amount);
        payment.setCurrency(USD);
        payment.setExpiresAt(expiresAt);
        Optional<PaymentGateway> gateway = gateways.forMethod(method.name());
        if (gateway.isPresent()) {
            // the payment holds what the QR charges, so Bakong's answer is compared in the same currency
            if (chargesKhr()) {
                payment.setAmount(toKhr(amount));
                payment.setCurrency(KHR);
            }
            GatewayCharge charge = gateway.get().createCharge(new ChargeRequest(reference, payment.getAmount(),
                    payment.getCurrency(), expiresAt));
            payment.setProvider(gateway.get().provider());
            payment.setProviderRef(charge.providerRef());
            payment.setQrString(charge.qrString());
            payment.setQrMd5(charge.qrString() == null ? null : charge.providerRef());
            payment.setRedirectUrl(charge.redirectUrl());
        }
        return paymentRepository.save(payment);
    }

    private boolean chargesKhr() {
        return properties.khqr() != null && KHR.equalsIgnoreCase(properties.khqr().currency());
    }

    /** USD total × riel per dollar, whole riel (HALF_UP), kept at the column's scale 2. */
    private BigDecimal toKhr(BigDecimal usd) {
        BigDecimal rate = properties.khqr().khrPerUsd();
        if (rate == null || rate.signum() <= 0) {
            throw new IllegalStateException("app.payment.khqr.khr-per-usd must be set to charge KHR (FX_KHR_PER_USD)");
        }
        return usd.multiply(rate).setScale(0, RoundingMode.HALF_UP).setScale(2);
    }

    /** Cancel / expiry: a still-PENDING payment becomes CANCELLED. Paid ones stay for the refund flow. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void cancelPending(Long orderId) {
        paymentRepository.lockByOrderId(orderId)
                .filter(payment -> payment.getStatus() == PaymentStatus.PENDING)
                .ifPresent(payment -> payment.setStatus(PaymentStatus.CANCELLED));
    }

    @Transactional(readOnly = true)
    public Optional<PaymentView> findForOrder(Long orderId) {
        return paymentRepository.findByOrderId(orderId).map(this::toView);
    }

    /**
     * An unpaid subscription purchase was cancelled or expired: its still-PENDING payment becomes CANCELLED. Call
     * it after locking the subscription (subscription, then payment). A payment that arrives later still activates
     * the period (see {@code SubscriptionPaymentSucceededEvent}).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void cancelPendingForSubscription(Long subscriptionId) {
        paymentRepository.lockByUserSubscriptionId(subscriptionId)
                .filter(payment -> payment.getStatus() == PaymentStatus.PENDING)
                .ifPresent(payment -> payment.setStatus(PaymentStatus.CANCELLED));
    }

    @Transactional(readOnly = true)
    public Optional<PaymentView> findForSubscription(Long subscriptionId) {
        return paymentRepository.findByUserSubscriptionId(subscriptionId).map(this::toView);
    }

    /**
     * An admin cancelled a paid period: its SUCCESS payment gets {@code refund_required}, and the existing
     * "mark refunded by hand" flow (ADMIN, {@code PaymentSettlementService.markRefundedByHand}) finishes it.
     *
     * @return the payment's public id if it was flagged; empty if there is no SUCCESS payment to refund
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<UUID> flagRefundForSubscription(Long subscriptionId) {
        return paymentRepository.lockByUserSubscriptionId(subscriptionId)
                .filter(payment -> payment.getStatus() == PaymentStatus.SUCCESS)
                .map(payment -> {
                    payment.setRefundRequired(true);
                    return payment.getPublicId();
                });
    }

    private PaymentView toView(Payment payment) {
        boolean khqr = payment.getMethod() == PaymentMethod.KHQR;
        boolean simulate = khqr && properties.simulate() != null && properties.simulate().enabled()
                && properties.bakong() != null && "fake".equals(properties.bakong().mode());
        return new PaymentView(payment.getPublicId(), payment.getMethod().name(), payment.getStatus().name(),
                payment.getAmount(), payment.getCurrency(), payment.getQrString(), payment.getRedirectUrl(),
                payment.getExpiresAt(), payment.getPaidAt(), payment.isRefundRequired(),
                khqr && bakong.verificationDelayed(), simulate);
    }
}
