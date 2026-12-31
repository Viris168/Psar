package com.psar.ai.config;

import com.psar.ai.service.chat.ChatProvider;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** The production parser, dispatcher and provider guard with a socket-free frame source. */
public final class TerminalUsageFixture {
    private TerminalUsageFixture() {}

    public static ChatProvider provider(AiProperties ai, List<String> frames, AtomicInteger calls) {
        var model = new DeepSeekChatModel(ai, request -> {
            calls.incrementAndGet();
            return Flux.fromIterable(frames);
        });
        return new ChatProviderConfig().chatProvider(model, ai);
    }
}
