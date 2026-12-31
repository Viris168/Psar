package com.psar.ai.service.chat;

import com.psar.ai.config.AiProperties;
import com.psar.common.exception.ApiException;
import com.psar.common.exception.ErrorCode;
import org.springframework.ai.tokenizer.JTokkitTokenCountEstimator;

import java.time.Duration;
import java.util.function.LongSupplier;

/** One monotonic deadline. Every phase spends the same allowance. */
public final class TurnBudget {
    private final LongSupplier nanos;
    private final long deadline;

    public TurnBudget(Duration timeout, LongSupplier nanos) {
        this.nanos = nanos;
        this.deadline = nanos.getAsLong() + timeout.toNanos();
    }

    public long remaining() {
        long left = deadline - nanos.getAsLong();
        if (left <= 0) throw new Timeout();
        return left;
    }

    static final class Timeout extends ApiException {
        Timeout() {
            super(ErrorCode.AI_TIMEOUT, "Chat timed out");
        }
    }

    // Load the tokenizer only when chat is used. Provider-specific output caps remain authoritative.
    private static final class Tokens {
        static final JTokkitTokenCountEstimator ESTIMATOR = new JTokkitTokenCountEstimator();
    }

    public static int tokens(String text) {
        return Tokens.ESTIMATOR.estimate(text);
    }

    public static final class Tools {
        private final AiProperties settings;
        private int rounds;
        private int calls;
        private boolean closed;

        public Tools(AiProperties settings) {
            this.settings = settings;
        }

        public synchronized void claim(int count) {
            if (closed || count < 1 || rounds >= settings.maxToolRounds()
                    || count > settings.maxToolCalls() - calls) throw new ChatLimits.Limited();
            rounds++;
            calls += count;
        }

        public synchronized void close() {
            closed = true;
        }
    }
}
