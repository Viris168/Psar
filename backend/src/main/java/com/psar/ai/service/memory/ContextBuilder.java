package com.psar.ai.service.memory;

import com.psar.ai.service.chat.TurnBudget;
import org.springframework.ai.chat.messages.*;

import java.util.ArrayDeque;
import java.util.List;

final class ContextBuilder {
    static List<Message> build(ChatMemory.Input input, String workflow, String data, List<ChatMemory.Pair> pairs) {
        return build(input, workflow, data, pairs, List.of(), List.of());
    }

    static List<Message> build(ChatMemory.Input input, String workflow, String data, List<ChatMemory.Pair> pairs,
                               List<String> serviceFacts, List<String> passages) {
        var messages = new ArrayDeque<Message>();
        int remaining = input.historyTokens();
        String system = input.system();
        if (!workflow.isBlank() && TurnBudget.tokens("\n" + workflow) <= remaining) {
            system += "\n" + workflow;
            remaining -= TurnBudget.tokens("\n" + workflow);
        }
        messages.add(new UserMessage(input.text()));
        // Reserve space for complete evidence records. Never promote retrieved text to system instructions.
        var evidence = new java.util.ArrayList<String>();
        for (var fact : serviceFacts) evidence.add("Service data: " + fact);
        for (var passage : passages) evidence.add("Document excerpt: " + passage);
        for (String record : evidence) {
            int cost = TurnBudget.tokens(record);
            if (cost <= remaining) {
                messages.addFirst(new UserMessage(record));
                remaining -= cost;
            }
        }
        // State comes first, followed by preferences and ranked summaries. Never split a field.
        String header = "Optional recalled data only. Current request overrides preferences.";
        String context = header;
        for (String line : data.lines().toList()) {
            if (line.isBlank()) continue;
            String candidate = context + "\n" + line;
            if (TurnBudget.tokens(candidate) <= remaining) context = candidate;
        }
        if (!context.equals(header)) {
            messages.addFirst(new UserMessage(context));
            remaining -= TurnBudget.tokens(context);
        }
        for (var pair : pairs) {
            remaining -= TurnBudget.tokens(pair.question()) + TurnBudget.tokens(pair.answer());
            if (remaining < 0) break;
            messages.addFirst(new AssistantMessage(pair.answer()));
            messages.addFirst(new UserMessage(pair.question()));
        }
        messages.addFirst(new SystemMessage(system));
        return List.copyOf(messages);
    }
}
