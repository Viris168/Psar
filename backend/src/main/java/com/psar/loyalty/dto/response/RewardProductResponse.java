package com.psar.loyalty.dto.response;

import java.util.UUID;

/** The product a FREE_PRODUCT reward / voucher gives (one unit). */
public record RewardProductResponse(UUID publicId, String slug, String name) {
}
