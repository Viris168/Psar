package com.psar.subscription.controller;

import com.psar.common.security.AuthenticatedUser;
import com.psar.common.web.PageResponse;
import com.psar.subscription.dto.request.AdminCancelSubscriptionRequest;
import com.psar.subscription.dto.response.AdminSubscriptionDetailResponse;
import com.psar.subscription.dto.response.AdminSubscriptionResponse;
import com.psar.subscription.dto.response.AdminUserSubscriptionResponse;
import com.psar.subscription.entity.SubscriptionStatus;
import com.psar.subscription.service.AdminSubscriptionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@Tag(name = "Admin - subscriptions")
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminSubscriptionController {

    private final AdminSubscriptionService adminSubscriptionService;

    @Operation(summary = "List subscription periods (sort: createdAt, startDate, endDate, paidAt, status; "
            + "default newest first)")
    @GetMapping("/subscriptions")
    @PreAuthorize("hasAnyRole('ADMIN', 'MANAGER')")
    public PageResponse<AdminSubscriptionResponse> list(
            @RequestParam(required = false) SubscriptionStatus status,
            @Parameter(description = "Customer's user publicId") @RequestParam(required = false) UUID user,
            @ParameterObject @PageableDefault(size = 20) Pageable pageable) {
        return adminSubscriptionService.list(new AdminSubscriptionService.Filter(status, user), pageable);
    }

    @Operation(summary = "One subscription period with its payment")
    @GetMapping("/subscriptions/{publicId}")
    @PreAuthorize("hasAnyRole('ADMIN', 'MANAGER')")
    public AdminSubscriptionDetailResponse get(@PathVariable UUID publicId) {
        return adminSubscriptionService.get(publicId);
    }

    @Operation(summary = "A customer's membership now and their subscription periods (newest first)")
    @GetMapping("/users/{publicId}/subscription")
    @PreAuthorize("hasAnyRole('ADMIN', 'MANAGER')")
    public AdminUserSubscriptionResponse forUser(@PathVariable UUID publicId,
                                                 @ParameterObject @PageableDefault(size = 20) Pageable pageable) {
        return adminSubscriptionService.forUser(publicId, pageable);
    }

    @Operation(summary = "Cancel the customer's latest paid period (reason required, audited): its payment is "
            + "flagged for a refund by hand; 409 SUBSCRIPTION_NOT_CANCELLABLE for any other period")
    @PostMapping("/subscriptions/{publicId}/cancel")
    @PreAuthorize("hasRole('ADMIN')")
    public AdminSubscriptionDetailResponse cancel(@PathVariable UUID publicId,
                                                  @Valid @RequestBody AdminCancelSubscriptionRequest request,
                                                  @AuthenticationPrincipal AuthenticatedUser me) {
        return adminSubscriptionService.cancel(publicId, request, me.userId());
    }
}
