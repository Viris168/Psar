package com.psar.ai.service.chat;

import com.psar.ai.config.AiProperties;
import com.psar.common.exception.ApiException;
import com.psar.common.exception.ErrorCode;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.function.LongSupplier;

/** Per application instance. No database or provider calls under the admission lock. */
final class ChatLimits {
    private static final long MINUTE = Duration.ofMinutes(1).toNanos();
    private final AiProperties settings;
    private final LongSupplier nanos;
    private final Map<Long, Window> users = new HashMap<>();
    private long lastSweep;
    private int active;

    private static final class Window {
        final ArrayDeque<Long> requests = new ArrayDeque<>();
        int active;

        void expire(long now) {
            while (!requests.isEmpty() && now - requests.peekFirst() >= MINUTE) requests.removeFirst();
        }
    }

    ChatLimits(AiProperties settings, LongSupplier nanos) {
        this.settings = settings;
        this.nanos = nanos;
        lastSweep = nanos.getAsLong();
    }

    synchronized Permit acquire(long userId) {
        long now = nanos.getAsLong();
        if (now - lastSweep >= MINUTE) {
            users.values().removeIf(window -> {
                window.expire(now);
                return window.active == 0 && window.requests.isEmpty();
            });
            lastSweep = now;
        }
        if (active >= settings.maxConcurrentStreams()) throw new Limited();
        Window window = users.computeIfAbsent(userId, ignored -> new Window());
        window.expire(now);
        if (window.active >= settings.maxStreamsPerUser()
                || window.requests.size() >= settings.requestsPerMinute()) throw new Limited();
        window.requests.addLast(now);
        window.active++;
        active++;
        return new Permit(window);
    }

    final class Permit implements AutoCloseable {
        private Window window;

        private Permit(Window window) {
            this.window = window;
        }

        @Override
        public void close() {
            synchronized (ChatLimits.this) {
                if (window == null) return;
                window.active--;
                active--;
                window = null;
            }
        }
    }

    static final class Limited extends ApiException {
        Limited() {
            super(ErrorCode.AI_RATE_LIMITED, "Chat limit reached. Try again later.");
        }
    }
}
