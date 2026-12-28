package com.psar.ai.controller;

import com.psar.ai.service.rag.PolicyAnswers;
import com.psar.ai.service.rag.Retriever;
import com.psar.ai.service.tool.Actor;
import com.psar.common.security.AuthenticatedUser;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
@ConditionalOnProperty(name="app.ai.rag.enabled",havingValue="true")
public class CitationController {
    private final PolicyAnswers policies;
    private final Actor.Resolver actors;

    @GetMapping("/api/chat/conversations/{id}/messages/{messageId}/citations/{chunkIndex}")
    public Retriever.Passage source(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable UUID id,
            @PathVariable UUID messageId,@PathVariable int chunkIndex,@RequestParam UUID documentId) {
        return policies.source(actors.requireActive(user.userId()),id,messageId,documentId,chunkIndex);
    }
}
