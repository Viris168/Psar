package com.psar.ai.service.chat;

import java.util.function.Consumer;

/** Only sanitized context crosses this boundary. Return on completion or throw on failure. */
@FunctionalInterface
public interface ChatProvider {
    void stream(String prompt, Consumer<String> delta);
}
