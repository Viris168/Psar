package com.psar.ai.service.cost;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.UUID;

@Validated
@ConfigurationProperties("app.ai.cost")
record CostSettings(@DefaultValue("true") boolean enabled, @DefaultValue("true") boolean paidEnabled,
                    @PositiveOrZero long requestTokens, @PositiveOrZero long userDailyTokens,
                    @PositiveOrZero long conversationTokens,
                    @DefaultValue("0") @PositiveOrZero BigDecimal dailyUsd,
                    @DefaultValue("0") @PositiveOrZero BigDecimal userDailyUsd,
                    @DefaultValue("0") @PositiveOrZero BigDecimal conversationUsd,
                    boolean routingEnabled, @PositiveOrZero @Max(100) int treatmentPercent,
                    @DefaultValue("") String fastModel, @DefaultValue("") String defaultPrice,
                    @DefaultValue("") String fastPrice,
                    @DefaultValue("false") boolean localRepliesEnabled,
                    @DefaultValue("false") boolean adaptiveOutputEnabled,
                    @Positive @DefaultValue("32") int policySelectorTokens,
                    @Positive @DefaultValue("200") int simpleOutputTokens,
                    @Positive @DefaultValue("500") int comparisonOutputTokens,
                    @Positive @DefaultValue("1000") int complexOutputTokens) {

    @ConstructorBinding
    CostSettings {}

    // Existing cost probes exercise the original configuration, without treatment changes.
    CostSettings(boolean enabled, boolean paidEnabled, long requestTokens, long userDailyTokens,
                 long conversationTokens, BigDecimal dailyUsd, BigDecimal userDailyUsd,
                 BigDecimal conversationUsd, boolean routingEnabled, int treatmentPercent,
                 String fastModel, String defaultPrice, String fastPrice) {
        this(enabled, paidEnabled, requestTokens, userDailyTokens, conversationTokens,
                dailyUsd, userDailyUsd, conversationUsd, routingEnabled, treatmentPercent,
                fastModel, defaultPrice, fastPrice, false, false, 32, 200, 500, 1000);
    }

    boolean moneyCapped() {
        return dailyUsd.signum() > 0 || userDailyUsd.signum() > 0 || conversationUsd.signum() > 0;
    }

    String cohort(UUID conversation) {
        if (!enabled || !routingEnabled || treatmentPercent == 0) return "OFF";
        return Math.floorMod(conversation.hashCode(), 100) < treatmentPercent ? "TREATMENT" : "CONTROL";
    }

    // Version and rates are saved together. Historic estimates never depend on today's configuration.
    record Price(String snapshot, BigDecimal input, BigDecimal cached, BigDecimal output) {
        static Price parse(String value) {
            if (value == null || value.isBlank()) return null;
            if (!value.matches("[A-Za-z0-9._-]{1,64}(:[0-9]{1,7}(\\.[0-9]{1,9})?){3}"))
                throw new IllegalArgumentException("Expected version:input:cached:output prices per million tokens");
            var fields = value.split(":");
            return new Price(value, new BigDecimal(fields[1]), new BigDecimal(fields[2]), new BigDecimal(fields[3]));
        }

        // The provider may omit cache counts. Use the same upper bound for admission and settlement.
        BigDecimal unknownCacheUsd(long prompt, long completion) {
            return usd(prompt, cached.compareTo(input) > 0 ? prompt : 0L, completion);
        }

        BigDecimal usd(long prompt, long cachedTokens, long completion) {
            return input.multiply(BigDecimal.valueOf(prompt - cachedTokens))
                    .add(cached.multiply(BigDecimal.valueOf(cachedTokens)))
                    .add(output.multiply(BigDecimal.valueOf(completion)))
                    .movePointLeft(6).setScale(9, RoundingMode.CEILING);
        }
    }
}
