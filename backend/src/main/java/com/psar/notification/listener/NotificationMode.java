package com.psar.notification.listener;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/** Use the actual producer registration so the legacy path cannot disagree with the feature flags. */
@Component
public record NotificationMode(ObjectProvider<NotificationOutbox> producer) {
    public boolean enabled() {
        return producer.getIfAvailable() != null;
    }
}
