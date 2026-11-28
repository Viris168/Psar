package com.psar.loyalty.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * An admin adds (delta > 0, expiring in a year) or removes (delta < 0, never below 0) points. The note is
 * required (422 when blank): it is audited and shown in the customer's history.
 */
public record PointsAdjustmentRequest(
        @Schema(description = "Points to add (> 0) or remove (< 0); not 0", example = "200")
        @NotNull @Min(-1_000_000) @Max(1_000_000) Integer delta,
        @Schema(description = "Why (required)", example = "Sorry for the late delivery")
        @Size(max = 500) String note
) {
}
