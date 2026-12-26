package com.psar.ai.service.chat;

import org.springframework.ai.chat.messages.Message;

import java.util.List;
import java.util.function.Consumer;

/** Preserve role boundaries between the system instruction, prior turns and the current request. */
@FunctionalInterface
public interface ChatProvider {
    void stream(List<Message> messages, Consumer<String> delta);
}
