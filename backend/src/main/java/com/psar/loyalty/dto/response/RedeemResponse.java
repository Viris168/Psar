package com.psar.loyalty.dto.response;

/** The new voucher and the points left after paying for it. */
public record RedeemResponse(VoucherResponse voucher, int pointsBalance) {
}
