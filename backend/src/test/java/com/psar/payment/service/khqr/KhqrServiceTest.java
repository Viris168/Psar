package com.psar.payment.service.khqr;

import com.psar.payment.config.PaymentProperties;
import com.psar.payment.config.PaymentProperties.Khqr.AccountType;
import kh.gov.nbc.bakong_khqr.BakongKHQR;
import kh.gov.nbc.bakong_khqr.model.KHQRDecodeData;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The hand-built KHQR (as in the Booking-api project), checked against the NBC SDK's own verify / decode. */
class KhqrServiceTest {

    private static final Instant EXPIRES_AT = Instant.now().plus(15, ChronoUnit.MINUTES);

    private final KhqrService service = new KhqrService(properties(khqr("psar_shop@devb", AccountType.INDIVIDUAL,
            null, null, "Psar Shop", "Phnom Penh")), Clock.systemUTC());

    @Test
    void generate_validOrder_qrPassesSdkVerifyAndDecodesToAmountAndBillNumber() {
        KhqrCode code = service.generate(new KhqrRequest("ORD-000042", new BigDecimal("12.50"), "USD", EXPIRES_AT));

        assertThat(code.md5()).hasSize(32).isEqualTo(KhqrService.md5(code.qr()));
        assertThat(BakongKHQR.verify(code.qr()).getData().isValid()).isTrue();
        KHQRDecodeData decoded = BakongKHQR.decode(code.qr()).getData();
        assertThat(decoded.getTransactionAmount()).isEqualTo("12.50");
        assertThat(decoded.getBillNumber()).isEqualTo("ORD-000042");
        assertThat(decoded.getStoreLabel()).isEqualTo("Psar");
        assertThat(decoded.getTerminalLabel()).isEqualTo("WEB");
        assertThat(decoded.getBakongAccountID()).isEqualTo("psar_shop@devb");
        assertThat(decoded.getMerchantName()).isEqualTo("Psar Shop");
        assertThat(decoded.getMerchantCity()).isEqualTo("Phnom Penh");
        assertThat(decoded.getTransactionCurrency()).isEqualTo("840"); // ISO 4217 USD
        assertThat(Long.parseLong(decoded.getExpirationTimestamp())).isEqualTo(EXPIRES_AT.toEpochMilli());
    }

    @Test
    void generate_khr_wholeRielAndCurrency116() {
        KhqrCode code = service.generate(new KhqrRequest("ORD-1", new BigDecimal("20500.00"), "KHR", EXPIRES_AT));

        assertThat(BakongKHQR.verify(code.qr()).getData().isValid()).isTrue();
        KHQRDecodeData decoded = BakongKHQR.decode(code.qr()).getData();
        assertThat(decoded.getTransactionAmount()).isEqualTo("20500");
        assertThat(decoded.getTransactionCurrency()).isEqualTo("116"); // ISO 4217 KHR
    }

    @Test
    void generate_fixedClock_sameBytesAsBookingApiGenerator() {
        Instant created = Instant.ofEpochMilli(1796400000000L);
        KhqrService fixed = new KhqrService(properties(khqr("psar_shop@devb", AccountType.INDIVIDUAL, null, null,
                "Psar Shop", "Phnom Penh")), Clock.fixed(created, ZoneOffset.UTC));

        KhqrCode code = fixed.generate(new KhqrRequest("ORD-000042", new BigDecimal("20500"), "KHR",
                created.plus(15, ChronoUnit.MINUTES)));

        assertThat(code.qr()).isEqualTo("00020101021229180014psar_shop@devb5204599953031165405205005802KH"
                + "5909Psar Shop6010Phnom Penh62290110ORD-0000420304Psar0703WEB"
                + "99340013179640000000001131796400900000" + "63049036");
    }

    @Test
    void generate_merchantAccount_tag30WithMerchantIdAndBank() {
        KhqrService merchant = new KhqrService(properties(khqr("psar_shop@devb", AccountType.MERCHANT, "M-123",
                "ABA Bank", "Psar Shop", "Phnom Penh")), Clock.systemUTC());

        KhqrCode code = merchant.generate(new KhqrRequest("ORD-2", BigDecimal.TEN, "USD", EXPIRES_AT));

        assertThat(BakongKHQR.verify(code.qr()).getData().isValid()).isTrue();
        KHQRDecodeData decoded = BakongKHQR.decode(code.qr()).getData();
        assertThat(decoded.getMerchantId()).isEqualTo("M-123");
        assertThat(decoded.getAcquiringBank()).isEqualTo("ABA Bank");
    }

    @Test
    void generate_amountRounding_halfUp() {
        assertThat(KhqrService.formatAmount(new BigDecimal("10.005"), KhqrService.Currency.USD)).isEqualTo("10.01");
        assertThat(KhqrService.formatAmount(new BigDecimal("0.1"), KhqrService.Currency.USD)).isEqualTo("0.10");
        assertThat(KhqrService.formatAmount(new BigDecimal("40.50"), KhqrService.Currency.KHR)).isEqualTo("41");

        for (String amount : new String[]{"10.005", "0.10", "19.99", "1234.56", "0.01"}) {
            KhqrCode code = service.generate(new KhqrRequest("ORD-1", new BigDecimal(amount), "USD", EXPIRES_AT));
            String sent = BakongKHQR.decode(code.qr()).getData().getTransactionAmount();
            assertThat(new BigDecimal(sent)).as(amount)
                    .isEqualByComparingTo(new BigDecimal(amount).setScale(2, RoundingMode.HALF_UP));
        }
    }

    @Test
    void crc16_standardCheckValue() {
        assertThat(KhqrService.crc16("123456789")).isEqualTo("29B1"); // CRC-16/CCITT-FALSE check value
    }

    @Test
    void generate_sameOrderDifferentAmount_differentMd5() {
        KhqrCode a = service.generate(new KhqrRequest("ORD-7", new BigDecimal("5.00"), "USD", EXPIRES_AT));
        KhqrCode b = service.generate(new KhqrRequest("ORD-7", new BigDecimal("5.01"), "USD", EXPIRES_AT));

        assertThat(a.md5()).isNotEqualTo(b.md5());
    }

    @Test
    void constructor_badMerchantSettings_failsAtStartup() {
        assertThatThrownBy(() -> new KhqrService(properties(khqr("", AccountType.INDIVIDUAL, null, null,
                "Psar Shop", "Phnom Penh")), Clock.systemUTC()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("BAKONG_ACCOUNT_ID");
        assertThatThrownBy(() -> new KhqrService(properties(khqr("a@b", AccountType.INDIVIDUAL, null, null,
                "A merchant name far over 25", "Phnom Penh")), Clock.systemUTC()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("merchant-name");
        assertThatThrownBy(() -> new KhqrService(properties(khqr("a@b", AccountType.INDIVIDUAL, null, null,
                "Psar Shop", "Phnom Penh Capital")), Clock.systemUTC()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("merchant-city");
        assertThatThrownBy(() -> new KhqrService(properties(khqr("a@b", AccountType.MERCHANT, null, null,
                "Psar Shop", "Phnom Penh")), Clock.systemUTC()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("BAKONG_MERCHANT_ID");
    }

    @Test
    void generate_unsupportedCurrencyOrMissingExpiry_throwsWithOrderNumber() {
        assertThatThrownBy(() -> service.generate(new KhqrRequest("ORD-9", BigDecimal.ONE, "EUR", EXPIRES_AT)))
                .isInstanceOf(KhqrGenerationException.class).hasMessageContaining("ORD-9");
        assertThatThrownBy(() -> service.generate(new KhqrRequest("ORD-9", BigDecimal.ONE, "USD", null)))
                .isInstanceOf(KhqrGenerationException.class);
        assertThatThrownBy(() -> service.generate(new KhqrRequest("ORD-9", BigDecimal.ONE, "USD",
                Instant.now().minusSeconds(1))))
                .isInstanceOf(KhqrGenerationException.class);
    }

    private static PaymentProperties.Khqr khqr(String accountId, AccountType type, String merchantId, String bank,
                                               String name, String city) {
        return new PaymentProperties.Khqr(accountId, type, merchantId, bank, name, city, "5999", "Psar", "WEB",
                "USD", new BigDecimal("4100"));
    }

    private static PaymentProperties properties(PaymentProperties.Khqr khqr) {
        return new PaymentProperties(khqr, null, null, null, null);
    }
}
