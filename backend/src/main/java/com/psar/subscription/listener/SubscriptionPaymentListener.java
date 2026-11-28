package com.psar.subscription.listener;

import com.psar.payment.event.SubscriptionPaymentSucceededEvent;
import com.psar.subscription.service.SubscriptionActivation;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The subscription side of payments, in the <b>same</b> transaction as the confirmation (plain
 * {@code @EventListener}), so "payment SUCCESS" and "subscription ACTIVE" commit or roll back together.
 */
@Component
@RequiredArgsConstructor
public class SubscriptionPaymentListener {

    private final SubscriptionActivation activation;

    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void onPaymentSucceeded(SubscriptionPaymentSucceededEvent event) {
        activation.activate(event.subscriptionId(), event.paymentId(), event.paidAt());
    }
}
