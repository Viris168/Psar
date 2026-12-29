package com.psar.ai.controller;

import com.psar.ai.service.metrics.AiMetrics;
import com.psar.common.security.AuthenticatedUser;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class AiMetricsController {
    private final AiMetrics metrics;

    @GetMapping("/api/admin/ai/metrics")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<AiMetrics.Report> report(@AuthenticationPrincipal AuthenticatedUser user) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(metrics.report(user.userId()));
    }
}
