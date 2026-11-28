package com.psar.loyalty.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

/** Admin create / update (PUT replaces every field; null {@code active} = unchanged, true on create). */
public record PointRuleRequest(
        @Schema(description = "An order whose (total − delivery fee) is strictly greater than this earns the "
                + "points; unique", example = "50.00")
        @NotNull @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal minAmount,
        @NotNull @Min(0) @Max(1_000_000) Integer points,
        @Schema(description = "Points for a member's order (subscriptions, Phase 8)")
        @NotNull @Min(0) @Max(1_000_000) Integer memberPoints,
        Boolean active
) {
}
