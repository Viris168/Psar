package com.psar.loyalty.dto.request;

import com.psar.loyalty.entity.RewardType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Admin create / update (PUT replaces every field). Rules that depend on the type (product, amount) are checked
 * by AdminRewardService and come back as 422 with field details.
 */
public record RewardRequest(
        @NotBlank @Size(max = 150) String name,
        @Size(max = 2000) String description,
        @Size(max = 500) String imageUrl,
        @NotNull @Positive Integer pointsCost,
        @NotNull RewardType rewardType,
        @Schema(description = "Product public id; required for FREE_PRODUCT, empty otherwise")
        UUID productId,
        @Schema(description = "$ off; required (> 0) for DISCOUNT_VOUCHER, empty otherwise")
        @Digits(integer = 10, fraction = 2) BigDecimal discountAmount,
        @Schema(description = "How many can still be redeemed; empty = unlimited")
        @PositiveOrZero Integer stock,
        @Schema(description = "Days a voucher stays usable after redeeming; omitted = 30 on create, unchanged on "
                + "update")
        @Min(1) @Max(3650) Integer voucherValidDays,
        @Schema(description = "Omitted = true on create, unchanged on update") Boolean active
) {
}
