package com.psar.common.exception;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

/**
 * Every error the API can return. The name is the stable "code" the frontend switches on
 * (and translates); the message is for humans and may change.
 */
@Getter
@RequiredArgsConstructor
public enum ErrorCode {

    // 400
    VALIDATION_FAILED(HttpStatus.BAD_REQUEST),
    MALFORMED_REQUEST(HttpStatus.BAD_REQUEST),
    BAD_REQUEST(HttpStatus.BAD_REQUEST),

    // 401
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED),
    INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED),
    INVALID_TOKEN(HttpStatus.UNAUTHORIZED),

    // 403
    FORBIDDEN(HttpStatus.FORBIDDEN),
    ACCOUNT_DISABLED(HttpStatus.FORBIDDEN),

    // 404 / 405 / 415
    NOT_FOUND(HttpStatus.NOT_FOUND),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED),
    UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE),

    // 409
    CONFLICT(HttpStatus.CONFLICT),
    EMAIL_ALREADY_EXISTS(HttpStatus.CONFLICT),
    SKU_ALREADY_EXISTS(HttpStatus.CONFLICT),
    INSUFFICIENT_STOCK(HttpStatus.CONFLICT),
    /** e.g. receiving a purchase order that is already received or cancelled. */
    INVALID_STATUS(HttpStatus.CONFLICT),
    /** A promotion's usage limit was reached while checking out (the whole checkout rolls back). */
    PROMOTION_EXHAUSTED(HttpStatus.CONFLICT),
    /** The customer's points balance can't cover this (redeem, admin adjustment). */
    INSUFFICIENT_POINTS(HttpStatus.CONFLICT),
    /** The reward's last item was taken while redeeming. */
    REWARD_OUT_OF_STOCK(HttpStatus.CONFLICT),
    /** The voucher was used (or expired) while checking out (the whole checkout rolls back). */
    VOUCHER_USED(HttpStatus.CONFLICT),
    /** The customer already has an unpaid subscription purchase: pay it or cancel it first. */
    SUBSCRIPTION_PENDING(HttpStatus.CONFLICT),
    /** This subscription period can't be cancelled (customer: only unpaid ones; admin: only the latest paid one). */
    SUBSCRIPTION_NOT_CANCELLABLE(HttpStatus.CONFLICT),

    // 413
    PAYLOAD_TOO_LARGE(HttpStatus.PAYLOAD_TOO_LARGE),

    // 422
    BUSINESS_RULE(HttpStatus.UNPROCESSABLE_ENTITY),
    /** Checkout with a coupon that can't be used (unknown, ended, used up, below its minimum, …). */
    COUPON_INVALID(HttpStatus.UNPROCESSABLE_ENTITY),
    /** Checkout with a voucher that can't be used (unknown, used, expired, gives nothing off). */
    VOUCHER_INVALID(HttpStatus.UNPROCESSABLE_ENTITY),
    /** Buying a subscription plan that is no longer offered. */
    PLAN_INACTIVE(HttpStatus.UNPROCESSABLE_ENTITY),

    // 500
    AI_OUTPUT_INCOMPLETE(HttpStatus.UNPROCESSABLE_ENTITY),
    AI_RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS),
    AI_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE),
    AI_TIMEOUT(HttpStatus.GATEWAY_TIMEOUT),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR);

    private final HttpStatus status;
}
