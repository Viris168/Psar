package com.psar.loyalty.entity;

/**
 * EARN: a delivered order (+). REDEEM: points spent on a reward (−). EXPIRE: unspent points past their date (−).
 * REFUND: a delivered order was refunded (−, or 0 when nothing was left to take back). ADJUST: by an admin (±).
 */
public enum PointTransactionType {
    EARN,
    REDEEM,
    EXPIRE,
    REFUND,
    ADJUST
}
