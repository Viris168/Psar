package com.psar.ai.controller;

import com.psar.ai.service.memory.MemoryPolicyService;
import com.psar.common.security.AuthenticatedUser;
import com.psar.common.web.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/chat/memory")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class MemoryController {
    private final MemoryPolicyService policy;
    public record Choice(@NotNull Boolean enabled) {}
    public record Correction(@NotBlank String value, @Positive long revision) {}

    @GetMapping("/consent")
    public MemoryPolicyService.Consent consent(@AuthenticationPrincipal AuthenticatedUser me) {
        return policy.consent(me.userId());
    }

    @PutMapping("/consent")
    public MemoryPolicyService.Consent consent(@AuthenticationPrincipal AuthenticatedUser me,
                                               @Valid @RequestBody Choice choice) {
        return policy.consent(me.userId(), choice.enabled());
    }

    @GetMapping("/items")
    public PageResponse<MemoryPolicyService.Item> items(@AuthenticationPrincipal AuthenticatedUser me, Pageable page) {
        return policy.items(me.userId(),page);
    }

    @PatchMapping("/items/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void correct(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID id,
                        @Valid @RequestBody Correction correction) {
        policy.change(me.userId(),id,correction.value(),correction.revision());
    }

    @DeleteMapping("/items/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID id) {
        policy.change(me.userId(),id,null,0);
    }

    @DeleteMapping("/items")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void forget(@AuthenticationPrincipal AuthenticatedUser me) {
        policy.forgetAll(me.userId());
    }
}
