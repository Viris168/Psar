package com.psar.subscription.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;

/** An admin cancels a paid period. The reason is required (422 when blank): it is audited and kept on the row. */
public record AdminCancelSubscriptionRequest(
        @Schema(description = "Why (required)", example = "Customer asked for a refund on the first day")
        @Size(max = 500) String reason
) {
}
