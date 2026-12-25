package com.psar.notification.service;

/** Adapter for a persisted delivery. Implementations resolve the verified recipient at send time. */
@FunctionalInterface
public interface TelegramSender {
    void send(long deliveryId);
}
