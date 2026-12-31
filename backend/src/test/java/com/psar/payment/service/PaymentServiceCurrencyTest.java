package com.psar.payment.service;

import com.psar.payment.config.PaymentProperties;
import com.psar.payment.dto.response.PaymentView;
import com.psar.payment.entity.PaymentProvider;
import com.psar.payment.gateway.ChargeRequest;
import com.psar.payment.gateway.GatewayCharge;
import com.psar.payment.gateway.PaymentGateway;
import com.psar.payment.gateway.PaymentGateways;
import com.psar.payment.repository.PaymentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Which currency a KHQR payment charges and stores (BAKONG_CURRENCY / FX_KHR_PER_USD). */
class PaymentServiceCurrencyTest {

    private static final Instant EXPIRES_AT = Instant.now().plusSeconds(900);

    private final PaymentRepository repository = mock(PaymentRepository.class);
    private final PaymentGateway khqr = mock(PaymentGateway.class);

    @BeforeEach
    void setUp() {
        when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(khqr.supports("KHQR")).thenReturn(true);
        when(khqr.provider()).thenReturn(PaymentProvider.BAKONG_KHQR);
        when(khqr.createCharge(any())).thenReturn(new GatewayCharge("md5", "qr", null));
    }

    @Test
    void createForOrder_khrCurrency_chargesAndStoresWholeRiel() {
        PaymentView view = service("KHR").createForOrder(1L, "ORD-1", "KHQR", new BigDecimal("2.25"), EXPIRES_AT);

        ArgumentCaptor<ChargeRequest> charge = ArgumentCaptor.forClass(ChargeRequest.class);
        verify(khqr).createCharge(charge.capture());
        assertThat(charge.getValue().currency()).isEqualTo("KHR");
        assertThat(charge.getValue().amount()).isEqualByComparingTo("9225"); // 2.25 × 4100
        assertThat(view.currency()).isEqualTo("KHR");
        assertThat(view.amount()).isEqualByComparingTo("9225");
    }

    @Test
    void createForOrder_khrCurrency_roundsHalfUpToWholeRiel() {
        service("KHR").createForOrder(1L, "ORD-1", "KHQR", new BigDecimal("0.01"), EXPIRES_AT);

        ArgumentCaptor<ChargeRequest> charge = ArgumentCaptor.forClass(ChargeRequest.class);
        verify(khqr).createCharge(charge.capture());
        assertThat(charge.getValue().amount()).isEqualByComparingTo("41");
    }

    @Test
    void createForOrder_usdCurrency_chargesOrderTotal() {
        PaymentView view = service("USD").createForOrder(1L, "ORD-1", "KHQR", new BigDecimal("2.25"), EXPIRES_AT);

        assertThat(view.currency()).isEqualTo("USD");
        assertThat(view.amount()).isEqualByComparingTo("2.25");
    }

    @Test
    void createForOrder_cashOnDelivery_staysUsd() {
        PaymentView view = service("KHR").createForOrder(1L, "ORD-1", "CASH_ON_DELIVERY", new BigDecimal("2.25"),
                EXPIRES_AT);

        assertThat(view.currency()).isEqualTo("USD");
        assertThat(view.amount()).isEqualByComparingTo("2.25");
    }

    private PaymentService service(String currency) {
        PaymentProperties properties = new PaymentProperties(new PaymentProperties.Khqr("a@b",
                PaymentProperties.Khqr.AccountType.INDIVIDUAL, null, null, "Psar Shop", "Phnom Penh", "5999",
                "Psar", "WEB", currency, new BigDecimal("4100")), null, null, null, null);
        return new PaymentService(repository, new PaymentGateways(List.of(khqr)), properties, md5 -> java.util.Optional.empty());
    }
}
