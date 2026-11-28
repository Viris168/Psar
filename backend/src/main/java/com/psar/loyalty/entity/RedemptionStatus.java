package com.psar.loyalty.entity;

/** AVAILABLE → USED at checkout (→ AVAILABLE again if that order is cancelled); AVAILABLE → EXPIRED by date. */
public enum RedemptionStatus {
    AVAILABLE,
    USED,
    EXPIRED
}
