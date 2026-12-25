package com.psar.payment.service;

import com.psar.payment.entity.Payment;
import com.psar.payment.repository.PaymentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/** Out-of-date alerts must not ask staff to refund a customer a second time. */
@Service
@RequiredArgsConstructor
public class LatePaymentLookup {
    private final PaymentRepository payments;

    @Transactional(readOnly = true)
    public Optional<Long> outstandingOrderId(long paymentId) {
        return payments.findById(paymentId)
                .filter(Payment::isRefundRequired)
                .map(Payment::getOrderId);
    }
}
