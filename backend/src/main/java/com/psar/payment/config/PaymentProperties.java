package com.psar.payment.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;
import java.time.Duration;

/**
 * {@code app.payment.*}. Secrets (Bakong token, webhook secret) come from environment variables only and are
 * never logged or returned.
 *
 * @param khqr     the shop's Bakong account shown in every KHQR code
 * @param bakong   how payments are confirmed: {@code fake} (dev / tests, default) or {@code bakong}
 * @param webhook  shared secret for signed webhook calls
 * @param simulate dev / demo only: "simulate payment"
 * @param check    the payment-check job
 */
@ConfigurationProperties(prefix = "app.payment")
public record PaymentProperties(Khqr khqr, Bakong bakong, Webhook webhook, Simulate simulate, Check check) {

    /**
     * The KHQR every customer scans (same settings and env names as the Booking-api project).
     *
     * @param accountId            Bakong account the money lands in, e.g. {@code name@bank}
     * @param accountType          INDIVIDUAL (EMVCo tag 29) or MERCHANT (tag 30, also needs the next two)
     * @param merchantName         shown in the payer's banking app, at most 25 characters
     * @param merchantCity         at most 15 characters
     * @param merchantCategoryCode ISO 18245, 5999 = misc. retail
     * @param storeLabel           tag 62 sub-tag 03
     * @param terminalLabel        tag 62 sub-tag 07
     * @param currency             what the QR charges: USD (the order total) or KHR (the total × {@code khrPerUsd})
     * @param khrPerUsd            riel per dollar, used only when {@code currency} is KHR
     */
    public record Khqr(String accountId, AccountType accountType, String merchantId, String acquiringBank,
                       String merchantName, String merchantCity, String merchantCategoryCode,
                       String storeLabel, String terminalLabel, String currency, BigDecimal khrPerUsd) {

        public enum AccountType { INDIVIDUAL, MERCHANT }
    }

    /**
     * @param dailyLimit at most this many Bakong API calls per day (Phnom Penh time); Bakong allows 100 per day.
     *                   0 or less = no limit
     */
    public record Bakong(String mode, String baseUrl, String token, Duration timeout, int dailyLimit) {
        public boolean fake() {
            return !"bakong".equalsIgnoreCase(mode);
        }
    }

    public record Webhook(String secret) {
    }

    public record Simulate(boolean enabled) {
    }

    /**
     * @param minAge           only check payments at least this old (the customer needs time to scan)
     * @param interval         don't check the same payment more often than this
     * @param lateWindow       keep checking expired payments this long, to catch late payments
     */
    public record Check(Duration minAge, Duration interval, Duration lateWindow) {
    }
}
