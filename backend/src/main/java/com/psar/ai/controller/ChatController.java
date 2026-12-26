package com.psar.ai.controller;

import com.psar.ai.dto.request.SendMessage;
import com.psar.ai.dto.response.ChatMessage;
import com.psar.ai.dto.response.Conversation;
import com.psar.ai.service.chat.ChatStreamService;
import com.psar.ai.service.chat.ConversationService;
import com.psar.common.security.AuthenticatedUser;
import com.psar.common.web.PageResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.UUID;

@RestController
@RequestMapping("/api/chat/conversations")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class ChatController {
    private final ConversationService conversations;
    private final ChatStreamService streams;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Conversation create(@AuthenticationPrincipal AuthenticatedUser me) {
        return conversations.create(me.userId());
    }

    @GetMapping
    public PageResponse<Conversation> list(@AuthenticationPrincipal AuthenticatedUser me,
                                           @PageableDefault(size = 20) Pageable page) {
        return conversations.list(me.userId(), page);
    }

    @GetMapping("/{id}/messages")
    public PageResponse<ChatMessage> history(@AuthenticationPrincipal AuthenticatedUser me,
                                            @PathVariable UUID id, @PageableDefault(size = 20) Pageable page) {
        return conversations.history(me.userId(), id, page);
    }

    @DeleteMapping("/{id}/messages/{clientMessageId}/stream")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cancel(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID id,
                       @PathVariable UUID clientMessageId) {
        streams.cancel(me.userId(), id, clientMessageId);
    }

    @PostMapping(value = "/{id}/messages", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter send(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID id,
                           @Valid @RequestBody SendMessage request) {
        return streams.stream(me.userId(), id, request);
    }
}
