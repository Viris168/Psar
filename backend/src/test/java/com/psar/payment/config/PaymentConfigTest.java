package com.psar.payment.config;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** "Simulate payment" must never be possible against the real Bakong. */
class PaymentConfigTest {

    @Test
    void check_simulateWithRealBakong_failsAtStartup() {
        assertThatThrownBy(() -> PaymentConfig.checkSimulateOnlyWithFakeBakong(properties("bakong", true)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("PAYMENT_SIMULATE_ENABLED=false");
    }

    @Test
    void check_simulateWithFakeBakongOrRealWithoutSimulate_ok() {
        assertThatCode(() -> PaymentConfig.checkSimulateOnlyWithFakeBakong(properties("fake", true)))
                .doesNotThrowAnyException();
        assertThatCode(() -> PaymentConfig.checkSimulateOnlyWithFakeBakong(properties("bakong", false)))
                .doesNotThrowAnyException();
    }

    private static PaymentProperties properties(String mode, boolean simulate) {
        return new PaymentProperties(null, new PaymentProperties.Bakong(mode, "https://bakong.test", "t",
                Duration.ofSeconds(1), 0), null, new PaymentProperties.Simulate(simulate), null);
    }
}
