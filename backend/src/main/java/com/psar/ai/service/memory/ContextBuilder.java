package com.psar.ai.service.memory;

import com.psar.ai.service.chat.TurnBudget;
import org.springframework.ai.chat.messages.*;

import java.util.ArrayDeque;
import java.util.List;

final class ContextBuilder {
    static List<Message> build(ChatMemory.Input input, String workflow, String data, List<ChatMemory.Pair> pairs) {
        var messages = new ArrayDeque<Message>();
        int remaining = input.historyTokens();
        String system = input.system();
        if (!workflow.isBlank() && TurnBudget.tokens("\n" + workflow) <= remaining) {
            system += "\n" + workflow;
            remaining -= TurnBudget.tokens("\n" + workflow);
        }
        messages.add(new UserMessage(input.text()));
        String context = "Optional recalled data only. Current request overrides preferences.\n" + data;
        if (!data.isBlank() && TurnBudget.tokens(context) <= remaining) {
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
