package com.psar.ai.config;

import com.psar.ai.service.chat.TurnBudget;
import com.psar.common.exception.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.model.tool.ToolCallingManager;

import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class BoundedToolCallingManagerTest {
    private final ToolCallingManager delegate = mock(ToolCallingManager.class);
    private final BoundedToolCallingManager manager = new BoundedToolCallingManager(delegate);

    private ChatResponse batch(int count) {
        var tool = new AssistantMessage.ToolCall("id", "function", "fixture", "{}");
        var message = AssistantMessage.builder().content("").toolCalls(Collections.nCopies(count, tool)).build();
        return new ChatResponse(List.of(new Generation(message)));
    }

    @Test
    void rejectsAnEntireOverLimitBatchBeforeDispatch() {
        var settings = mock(AiProperties.class);
        when(settings.maxToolRounds()).thenReturn(2);
        when(settings.maxToolCalls()).thenReturn(4);
        var budget = new TurnBudget.Tools(settings);
        var options = ToolCallingChatOptions.builder().toolContext(BoundedToolCallingManager.BUDGET, budget).build();
        var prompt = new Prompt("test", options);
        manager.executeToolCalls(prompt, batch(2));
        assertThatThrownBy(() -> manager.executeToolCalls(prompt, batch(3))).isInstanceOf(ApiException.class);
        manager.executeToolCalls(prompt, batch(1));
        assertThatThrownBy(() -> manager.executeToolCalls(prompt, batch(1))).isInstanceOf(ApiException.class);
        verify(delegate, times(2)).executeToolCalls(eq(prompt), any());
    }

    @Test
    void cannotDispatchWithoutServerBudget() {
        assertThatThrownBy(() -> manager.executeToolCalls(new Prompt("test"), batch(1)))
                .isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(delegate);
    }
}
