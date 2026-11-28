package com.psar.subscription.dto.response;

import com.psar.common.web.PageResponse;

import java.util.UUID;

/** A customer's membership now and every period they bought (newest first). */
public record AdminUserSubscriptionResponse(
        UUID userPublicId,
        Membership membership,
        PageResponse<AdminSubscriptionResponse> periods
) {
}
