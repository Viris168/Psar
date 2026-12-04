package com.psar.payment.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Only the backend decides that money arrived: with the real Bakong ({@code app.payment.bakong.mode=bakong}),
 * "simulate payment" would let any customer mark their own order paid, so the app refuses to start with both on.
 */
@Configuration
@EnableConfigurationProperties(PaymentProperties.class)
public class PaymentConfig {

    public PaymentConfig(PaymentProperties properties) {
        checkSimulateOnlyWithFakeBakong(properties);
    }

    static void checkSimulateOnlyWithFakeBakong(PaymentProperties properties) {
        boolean simulate = properties.simulate() != null && properties.simulate().enabled();
        boolean realBakong = properties.bakong() != null && !properties.bakong().fake();
        if (simulate && realBakong) {
            throw new IllegalStateException("app.payment.simulate.enabled=true is not allowed with "
                    + "app.payment.bakong.mode=bakong: set PAYMENT_SIMULATE_ENABLED=false");
        }
    }
}
