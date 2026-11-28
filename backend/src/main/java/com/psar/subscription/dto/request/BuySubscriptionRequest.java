package com.psar.subscription.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/** Buy a plan: the plan's public id (from {@code GET /api/public/subscription-plans}). */
public record BuySubscriptionRequest(
        @Schema(description = "Plan public id") @NotNull UUID planId
) {
}
