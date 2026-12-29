package com.psar.ai.config;

import com.psar.ai.service.chat.TurnBudget;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.model.tool.ToolExecutionResult;
import org.springframework.ai.tool.definition.ToolDefinition;

import java.util.List;

/** Charge the entire batch before any callback runs, including recursive model rounds. */
@RequiredArgsConstructor
final class BoundedToolCallingManager implements ToolCallingManager {
    static final String BUDGET = "psar.turn.tools";
    private final ToolCallingManager delegate;

    @Override
    public List<ToolDefinition> resolveToolDefinitions(ToolCallingChatOptions options) {
        return delegate.resolveToolDefinitions(options);
    }

    @Override
    public ToolExecutionResult executeToolCalls(Prompt prompt, ChatResponse response) {
        if (!(prompt.getOptions() instanceof ToolCallingChatOptions options)
                || !(options.getToolContext().get(BUDGET) instanceof TurnBudget.Tools budget)) {
            throw new IllegalStateException("Missing tool budget");
        }
        int calls = response.getResults().stream().mapToInt(g -> g.getOutput().getToolCalls().size()).sum();
        budget.claim(calls);
        return delegate.executeToolCalls(prompt, response);
    }
}
