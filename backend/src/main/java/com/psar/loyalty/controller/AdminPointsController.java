package com.psar.loyalty.controller;

import com.psar.common.security.AuthenticatedUser;
import com.psar.loyalty.dto.request.PointsAdjustmentRequest;
import com.psar.loyalty.dto.response.AdminUserPointsResponse;
import com.psar.loyalty.dto.response.PointsAdjustmentResponse;
import com.psar.loyalty.service.AdminPointsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@Tag(name = "Admin - points")
@RestController
@RequestMapping("/api/admin/users/{publicId}/points")
@RequiredArgsConstructor
public class AdminPointsController {

    private final AdminPointsService adminPointsService;

    @Operation(summary = "A customer's points balance and history (newest first)")
    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'MANAGER')")
    public AdminUserPointsResponse points(@PathVariable UUID publicId, @ParameterObject Pageable pageable) {
        return adminPointsService.points(publicId, pageable);
    }

    @Operation(summary = "Add (delta > 0, expires in a year) or remove (delta < 0) points; note required, audited")
    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    public PointsAdjustmentResponse adjust(@PathVariable UUID publicId,
                                           @Valid @RequestBody PointsAdjustmentRequest request,
                                           @AuthenticationPrincipal AuthenticatedUser me) {
        return adminPointsService.adjust(publicId, request, me.userId());
    }
}
