package com.psar.loyalty.event;

/** A delivered order earned points (> 0). Published by PointsLedger; listeners run after commit. Ids only. */
public record PointsEarnedEvent(Long userId, Long orderId, int points, Long transactionId) {
}
