package com.psar.ai.controller;

import com.psar.ai.service.rag.PolicyDocuments;
import com.psar.ai.service.rag.PolicyDocuments.Document;
import com.psar.common.exception.BadRequestException;
import com.psar.common.security.AuthenticatedUser;
import com.psar.common.web.PageResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/admin/ai/documents")
@ConditionalOnProperty(name="app.ai.rag.enabled",havingValue="true")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class DocumentController {
    private final PolicyDocuments documents;

    @GetMapping
    public PageResponse<Document> list(@AuthenticationPrincipal AuthenticatedUser me, Pageable page) {
        return documents.list(me.userId(),page);
    }

    @PostMapping({"","/{id}/replace"})
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Document upload(@AuthenticationPrincipal AuthenticatedUser me, @RequestParam List<MultipartFile> file,
                           @RequestParam(defaultValue="PUBLIC") String audience,
                           @PathVariable(required=false) UUID id) throws IOException {
        if (file.size()!=1) throw new BadRequestException("One PDF required");
        return documents.upload(me.userId(),file.getFirst(),audience,id);
    }

    @PostMapping("/{id}/withdraw")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void withdraw(@AuthenticationPrincipal AuthenticatedUser me,@PathVariable UUID id) {
        documents.withdraw(me.userId(),id);
    }

    @PostMapping("/{id}/retry")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void retry(@AuthenticationPrincipal AuthenticatedUser me,@PathVariable UUID id) {
        documents.retry(me.userId(),id);
    }
}
