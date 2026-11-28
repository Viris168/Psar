package com.psar.loyalty.dto.response;

/**
 * What {@code VoucherService.forCheckout} found for an entered code: the voucher if this customer can use it now,
 * otherwise {@code problem} says why (for the customer). Whether it actually takes anything off this cart is
 * pricing's answer ({@code PricingResult.voucherStatus}).
 *
 * @param code    the entered code, normalised (trimmed, upper-case); null if none was entered
 * @param problem null if no code was entered or {@code offer} is set
 */
public record VoucherCheck(VoucherOffer offer, String code, String problem) {

    public static VoucherCheck none(String code) {
        return new VoucherCheck(null, code, null);
    }
}
