package com.psar.subscription.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * Admin create / update (PUT replaces every field). {@code durationMonths} (1 or 12) and {@code price} (> 0) are
 * checked by AdminSubscriptionPlanService and come back as 422 with field details.
 */
public record SubscriptionPlanRequest(
        @NotBlank @Size(max = 100) String name,
        @Schema(description = "1 (monthly) or 12 (yearly)", example = "1") @NotNull Integer durationMonths,
        @Schema(description = "Price of the whole period in USD, > 0", example = "4.99")
        @NotNull @Digits(integer = 10, fraction = 2) BigDecimal price,
        @Size(max = 2000) String description,
        @Schema(description = "Omitted = true on create, unchanged on update") Boolean freeCityDelivery,
        @Schema(description = "Omitted = true on create, unchanged on update") Boolean active
) {
}
