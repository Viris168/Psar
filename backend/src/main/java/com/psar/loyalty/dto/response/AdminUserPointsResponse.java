package com.psar.loyalty.dto.response;

import com.psar.common.web.PageResponse;

import java.util.UUID;

/** A customer's balance and one page of their history (newest first). */
public record AdminUserPointsResponse(
        UUID userPublicId,
        int balance,
        PageResponse<PointTransactionResponse> transactions
) {
}
