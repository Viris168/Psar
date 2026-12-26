package com.psar.ai;

import com.psar.ai.config.AiProperties;
import com.psar.ai.service.action.Proposals;
import com.psar.ai.service.tool.Tool;
import com.psar.ai.service.chat.ChatEvent;
import com.psar.ai.service.chat.ChatProvider;
import com.psar.ai.service.rag.Retriever;
import com.psar.ai.service.tool.Actor;
import com.psar.common.handler.ErrorResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class OfflineAi {
    private OfflineAi() {}

    public static final UUID TURN = UUID.fromString("00000000-0000-4000-8000-000000000011");
    public static final Retriever.Citation SOURCE = new Retriever.Citation(
            UUID.fromString("00000000-0000-4000-8000-000000000012"), 0, "Demo returns", 1);
    public static final Retriever SEARCH = (actor, query) ->
            actor.allows(Actor.Capability.PUBLIC_POLICY) && (query.contains("return") || query.contains("បង្វិល"))
                    ? List.of(new Retriever.Passage(SOURCE, "Returns within 7 days.")) : List.of();

    public static final Retriever.Embeddings EMBEDDINGS = text -> {
        float[] vector = new float[AiProperties.EMBEDDING_DIMENSIONS];
        vector[Math.floorMod(text.hashCode(), vector.length)] = 1;
        return vector;
    };

    public static final Tool<String, List<String>> PRODUCTS = Tool.guarded(
            id -> new Actor(id, com.psar.ai.service.tool.Actor.Role.STAFF), Actor.Capability.PRODUCTS,
            (actor, query) -> "A".equalsIgnoreCase(query) ? List.of("A") : List.of());

    public static List<ChatEvent> purchase() {
        var line = new Proposals.Line(UUID.fromString("00000000-0000-4000-8000-000000000015"), 5);
        var draft = new Proposals.Draft(UUID.fromString("00000000-0000-4000-8000-000000000014"), List.of(line));
        var summary = new Proposals.Summary(UUID.fromString("00000000-0000-4000-8000-000000000013"),
                draft, Proposals.Status.WAITING, Instant.parse("2027-01-01T00:15:00Z"), null);
        return List.of(new ChatEvent.Start(TURN, 1), new ChatEvent.Proposal(TURN, 2, summary),
                new ChatEvent.Done(TURN, 3));
    }

    public static final ChatProvider CHAT = (prompt, delta) -> {
        delta.accept("បង្វិលទំនិញ");
        delta.accept("ក្នុងរយៈពេល ៧ ថ្ងៃ។");
    };
    public static final ChatProvider FAILING = (prompt, delta) -> {
        delta.accept("បង្វិលទំនិញ");
        throw new IllegalStateException("private provider detail");
    };

    public static List<ChatEvent> turn(ChatProvider provider) {
        var events = new ArrayList<ChatEvent>();
        events.add(new ChatEvent.Start(TURN, 1));
        try {
            provider.stream(List.of(new org.springframework.ai.chat.messages.UserMessage("បង្វិលទំនិញ")), text -> events.add(new ChatEvent.Delta(TURN, events.size() + 1, text)));
            events.add(new ChatEvent.Citation(TURN, events.size() + 1, SOURCE));
            events.add(new ChatEvent.Done(TURN, events.size() + 1));
        } catch (IllegalStateException ex) {
            events.add(new ChatEvent.Error(TURN, events.size() + 1,
                    new ErrorResponse("AI_UNAVAILABLE", "Try again", java.util.Map.of(), Instant.EPOCH)));
        }
        return events;
    }
}
