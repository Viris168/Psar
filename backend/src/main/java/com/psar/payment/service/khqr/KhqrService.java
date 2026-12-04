package com.psar.payment.service.khqr;

import com.psar.payment.config.PaymentProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;

/**
 * Builds the KHQR string a customer scans, and the md5 Bakong is later asked about. Written by hand, the same way
 * as the Booking-api project's {@code KhqrGenerator} (which works against real banking apps), locally, no network.
 * <p>
 * KHQR is EMVCo: a flat list of {@code ID(2) + LENGTH(2) + VALUE} in a fixed order, closed by a CRC over
 * everything before it. Tag 99 (Bakong's own) carries creation and expiry in epoch milliseconds; it also makes
 * every QR unique, so two attempts for the same bill and amount never share an md5.
 * <p>
 * Bad merchant settings (no account, a name over 25 or a city over 15 characters, a MERCHANT account without
 * merchant id / acquiring bank) fail at startup: every banking app would refuse such a QR. Anything wrong with a
 * single request throws {@link KhqrGenerationException} (logged with the bill number), which rolls the checkout
 * back: never an order without its code.
 */
@Slf4j
@Service
public class KhqrService {

    // EMVCo tags, in the order Bakong emits them
    private static final String TAG_PAYLOAD_FORMAT = "00";
    private static final String TAG_POINT_OF_INITIATION = "01";
    private static final String TAG_INDIVIDUAL_ACCOUNT = "29";
    private static final String TAG_MERCHANT_ACCOUNT = "30";
    private static final String TAG_MERCHANT_CATEGORY = "52";
    private static final String TAG_CURRENCY = "53";
    private static final String TAG_AMOUNT = "54";
    private static final String TAG_COUNTRY = "58";
    private static final String TAG_MERCHANT_NAME = "59";
    private static final String TAG_MERCHANT_CITY = "60";
    private static final String TAG_ADDITIONAL_DATA = "62";
    private static final String TAG_TIMESTAMP = "99";
    private static final String TAG_CRC = "63";

    // sub-tags
    private static final String SUB_ACCOUNT_ID = "00";
    private static final String SUB_MERCHANT_ID = "01";
    private static final String SUB_ACQUIRING_BANK = "02";
    private static final String SUB_BILL_NUMBER = "01";
    private static final String SUB_STORE_LABEL = "03";
    private static final String SUB_TERMINAL_LABEL = "07";
    private static final String SUB_TIMESTAMP_CREATED = "00";
    private static final String SUB_TIMESTAMP_EXPIRES = "01";

    /** 12 = dynamic: carries an amount and is paid once. */
    private static final String DYNAMIC_QR = "12";
    private static final String DEFAULT_CATEGORY = "5999";

    private static final int MAX_MERCHANT_NAME = 25;
    private static final int MAX_MERCHANT_CITY = 15;
    private static final int MAX_BILL_NUMBER = 25;
    /** A TLV length is two digits. */
    private static final int MAX_VALUE_LENGTH = 99;

    private final PaymentProperties.Khqr config;
    private final Clock clock;

    public KhqrService(PaymentProperties properties, Clock clock) {
        this.config = properties.khqr();
        this.clock = clock;
        validateMerchantConfig();
    }

    /** {@code request.amount()} is already in {@code request.currency()} (USD or KHR). */
    public KhqrCode generate(KhqrRequest request) {
        String billNumber = request.billNumber();
        if (request.amount() == null || request.amount().signum() <= 0) {
            throw fail(billNumber, "amount must be positive");
        }
        if (request.expiresAt() == null) {
            throw fail(billNumber, "expiry is required");
        }
        Currency currency = Currency.of(request.currency());
        if (currency == null) {
            throw fail(billNumber, "unsupported currency " + request.currency());
        }
        Instant createdAt = clock.instant();
        if (!request.expiresAt().isAfter(createdAt)) {
            throw fail(billNumber, "expiry must be in the future");
        }

        StringBuilder qr = new StringBuilder();
        qr.append(tlv(TAG_PAYLOAD_FORMAT, "01"));
        qr.append(tlv(TAG_POINT_OF_INITIATION, DYNAMIC_QR));
        qr.append(accountTemplate());
        qr.append(tlv(TAG_MERCHANT_CATEGORY, orDefault(config.merchantCategoryCode(), DEFAULT_CATEGORY)));
        qr.append(tlv(TAG_CURRENCY, currency.numericCode));
        qr.append(tlv(TAG_AMOUNT, formatAmount(request.amount(), currency)));
        qr.append(tlv(TAG_COUNTRY, "KH"));
        qr.append(tlv(TAG_MERCHANT_NAME, config.merchantName()));
        qr.append(tlv(TAG_MERCHANT_CITY, config.merchantCity()));
        qr.append(additionalData(billNumber));
        qr.append(tlv(TAG_TIMESTAMP, tlv(SUB_TIMESTAMP_CREATED, Long.toString(createdAt.toEpochMilli()))
                + tlv(SUB_TIMESTAMP_EXPIRES, Long.toString(request.expiresAt().toEpochMilli()))));
        // the CRC covers its own id and length ("6304") but not its value
        qr.append(TAG_CRC).append("04");
        qr.append(crc16(qr.toString()));

        String payload = qr.toString();
        return new KhqrCode(payload, md5(payload));
    }

    /** Tag 29 (individual: account id only) or 30 (merchant: account id, merchant id, acquiring bank). */
    private String accountTemplate() {
        if (config.accountType() == PaymentProperties.Khqr.AccountType.MERCHANT) {
            return tlv(TAG_MERCHANT_ACCOUNT, tlv(SUB_ACCOUNT_ID, config.accountId())
                    + tlv(SUB_MERCHANT_ID, config.merchantId())
                    + tlv(SUB_ACQUIRING_BANK, config.acquiringBank()));
        }
        return tlv(TAG_INDIVIDUAL_ACCOUNT, tlv(SUB_ACCOUNT_ID, config.accountId()));
    }

    private String additionalData(String billNumber) {
        StringBuilder value = new StringBuilder(tlv(SUB_BILL_NUMBER, truncate(billNumber, MAX_BILL_NUMBER)));
        if (!isBlank(config.storeLabel())) {
            value.append(tlv(SUB_STORE_LABEL, truncate(config.storeLabel(), MAX_MERCHANT_NAME)));
        }
        if (!isBlank(config.terminalLabel())) {
            value.append(tlv(SUB_TERMINAL_LABEL, truncate(config.terminalLabel(), MAX_MERCHANT_NAME)));
        }
        return tlv(TAG_ADDITIONAL_DATA, value.toString());
    }

    /** One EMVCo triple: two-digit id, two-digit length, value. */
    static String tlv(String id, String value) {
        if (value.length() > MAX_VALUE_LENGTH) {
            throw new IllegalArgumentException("KHQR field " + id + " is " + value.length() + " characters");
        }
        return id + String.format("%02d", value.length()) + value;
    }

    /**
     * USD keeps two places ("12.50"); KHR has none ("20500"): a banking app reads "20500.00" as centimes and
     * refuses the QR. Rounded HALF_UP.
     */
    static String formatAmount(BigDecimal amount, Currency currency) {
        return amount.setScale(currency.decimals, RoundingMode.HALF_UP).toPlainString();
    }

    /** CRC-16/CCITT-FALSE (poly 0x1021, seed 0xFFFF, no reflection, no final xor), four uppercase hex digits. */
    static String crc16(String data) {
        int crc = 0xFFFF;
        for (byte b : data.getBytes(StandardCharsets.UTF_8)) {
            crc ^= (b & 0xFF) << 8;
            for (int bit = 0; bit < 8; bit++) {
                crc = (crc & 0x8000) != 0 ? (crc << 1) ^ 0x1021 : crc << 1;
                crc &= 0xFFFF;
            }
        }
        return String.format("%04X", crc);
    }

    /** Lowercase hex md5 of the whole payload: what Bakong's check_transaction_by_md5 is asked about. */
    static String md5(String payload) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("MD5")
                    .digest(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("MD5 is unavailable on this JVM", e);
        }
    }

    private void validateMerchantConfig() {
        if (config == null || isBlank(config.accountId())) {
            throw new IllegalStateException("app.payment.khqr.account-id must be set (BAKONG_ACCOUNT_ID)");
        }
        if (isBlank(config.merchantName()) || config.merchantName().length() > MAX_MERCHANT_NAME) {
            throw new IllegalStateException("app.payment.khqr.merchant-name must be 1-" + MAX_MERCHANT_NAME
                    + " characters (BAKONG_MERCHANT_NAME)");
        }
        if (isBlank(config.merchantCity()) || config.merchantCity().length() > MAX_MERCHANT_CITY) {
            throw new IllegalStateException("app.payment.khqr.merchant-city must be 1-" + MAX_MERCHANT_CITY
                    + " characters (BAKONG_MERCHANT_CITY)");
        }
        if (config.accountType() == PaymentProperties.Khqr.AccountType.MERCHANT
                && (isBlank(config.merchantId()) || isBlank(config.acquiringBank()))) {
            throw new IllegalStateException(
                    "A MERCHANT Bakong account needs BAKONG_MERCHANT_ID and BAKONG_ACQUIRING_BANK");
        }
    }

    private static KhqrGenerationException fail(String billNumber, String reason) {
        log.error("KHQR generation failed for order {}: {}", billNumber, reason);
        return new KhqrGenerationException("Could not create the KHQR code for order " + billNumber + ": " + reason);
    }

    private static String truncate(String value, int max) {
        return value == null ? "" : value.length() <= max ? value : value.substring(0, max);
    }

    private static String orDefault(String value, String fallback) {
        return isBlank(value) ? fallback : value;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /** The currencies a KHQR can charge: ISO 4217 numeric code and decimals. */
    enum Currency {
        USD("840", 2),
        KHR("116", 0);

        final String numericCode;
        final int decimals;

        Currency(String numericCode, int decimals) {
            this.numericCode = numericCode;
            this.decimals = decimals;
        }

        static Currency of(String code) {
            for (Currency currency : values()) {
                if (currency.name().equalsIgnoreCase(code)) {
                    return currency;
                }
            }
            return null;
        }
    }
}
