package com.psar.ai.service.chat;

import com.psar.ai.service.action.Proposals;
import com.psar.ai.service.rag.Retriever;
import com.psar.common.handler.ErrorResponse;
import java.util.UUID;

/** The SSE event name is separate from the JSON data. */
public sealed interface ChatEvent {
    UUID turnId();
    int seq();

    record Start(UUID turnId, int seq) implements ChatEvent {}
    record Delta(UUID turnId, int seq, String text) implements ChatEvent {}
    record Citation(UUID turnId, int seq, Retriever.Citation citation) implements ChatEvent {}
    record Proposal(UUID turnId, int seq, Proposals.Summary proposal) implements ChatEvent {}
    record Done(UUID turnId, int seq) implements ChatEvent {}
    record Error(UUID turnId, int seq, ErrorResponse error) implements ChatEvent {}

    default String eventName() {
        return getClass().getSimpleName().toLowerCase(java.util.Locale.ROOT);
    }
}
