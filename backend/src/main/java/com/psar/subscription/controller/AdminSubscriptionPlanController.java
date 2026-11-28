package com.psar.subscription.controller;

import com.psar.common.security.AuthenticatedUser;
import com.psar.common.web.PageResponse;
import com.psar.subscription.dto.request.SubscriptionPlanRequest;
import com.psar.subscription.dto.response.AdminSubscriptionPlanResponse;
import com.psar.subscription.service.AdminSubscriptionPlanService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@Tag(name = "Admin - subscription plans")
@RestController
@RequestMapping("/api/admin/subscription-plans")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminSubscriptionPlanController {

    private final AdminSubscriptionPlanService planService;

    @Operation(summary = "List subscription plans (active and inactive); shortest, then cheapest first by default")
    @GetMapping
    public PageResponse<AdminSubscriptionPlanResponse> list(@RequestParam(required = false) Boolean active,
                                                            @ParameterObject Pageable pageable) {
        return planService.list(active, pageable);
    }

    @Operation(summary = "Get one subscription plan")
    @GetMapping("/{publicId}")
    public AdminSubscriptionPlanResponse get(@PathVariable UUID publicId) {
        return planService.get(publicId);
    }

    @Operation(summary = "Create a subscription plan (durationMonths 1 or 12, price > 0; 409 if the name is taken)")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AdminSubscriptionPlanResponse create(@Valid @RequestBody SubscriptionPlanRequest request,
                                                @AuthenticationPrincipal AuthenticatedUser me) {
        return planService.create(request, me.userId());
    }

    @Operation(summary = "Replace a subscription plan's fields (periods already bought keep the old terms)")
    @PutMapping("/{publicId}")
    public AdminSubscriptionPlanResponse update(@PathVariable UUID publicId,
                                                @Valid @RequestBody SubscriptionPlanRequest request) {
        return planService.update(publicId, request);
    }

    @Operation(summary = "Deactivate a subscription plan (soft: no longer sold; set active = true with PUT to "
            + "restore it; periods already bought keep running)")
    @DeleteMapping("/{publicId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deactivate(@PathVariable UUID publicId) {
        planService.deactivate(publicId);
    }
}
