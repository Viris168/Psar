package com.psar.subscription.entity;

/**
 * PENDING: waiting for its KHQR payment. ACTIVE: paid and not ended (a renewal bought early is ACTIVE with a
 * future start). EXPIRED: ended. CANCELLED: never paid, or cancelled by an admin after paying.
 */
public enum SubscriptionStatus {
    PENDING, ACTIVE, EXPIRED, CANCELLED
}
