package com.psar.subscription.controller;

import com.psar.common.security.AuthenticatedUser;
import com.psar.common.web.PageResponse;
import com.psar.subscription.dto.request.BuySubscriptionRequest;
import com.psar.subscription.dto.response.MySubscriptionResponse;
import com.psar.subscription.dto.response.SubscriptionListItemResponse;
import com.psar.subscription.dto.response.SubscriptionResponse;
import com.psar.subscription.service.MySubscriptionService;
import com.psar.subscription.service.SubscriptionPurchaseService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Buying a membership and my subscription periods (customers). */
@Tag(name = "Subscriptions")
@RestController
@RequestMapping("/api/subscriptions")
@PreAuthorize("hasRole('CUSTOMER')")
@RequiredArgsConstructor
public class SubscriptionController {

    private final SubscriptionPurchaseService purchaseService;
    private final MySubscriptionService mySubscriptionService;

    @Operation(summary = "Buy a plan: returns the unpaid purchase with its KHQR to pay within 15 minutes "
            + "(422 PLAN_INACTIVE; 409 SUBSCRIPTION_PENDING if one is already waiting — pay or cancel it). "
            + "Buying while a member extends the membership: the new period starts when the current one ends")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public SubscriptionResponse buy(@AuthenticationPrincipal AuthenticatedUser me,
                                    @Valid @RequestBody BuySubscriptionRequest request) {
        return purchaseService.buy(me.userId(), request.planId());
    }

    @Operation(summary = "My membership now (plan, member until) and my unpaid purchase, if any")
    @GetMapping("/me")
    public MySubscriptionResponse me(@AuthenticationPrincipal AuthenticatedUser me) {
        return mySubscriptionService.me(me.userId());
    }

    @Operation(summary = "My subscription periods, newest first (sort parameter is ignored)")
    @GetMapping
    public PageResponse<SubscriptionListItemResponse> history(@AuthenticationPrincipal AuthenticatedUser me,
                                                              @ParameterObject @PageableDefault(size = 20)
                                                              Pageable pageable) {
        return mySubscriptionService.history(me.userId(), pageable);
    }

    @Operation(summary = "One of my subscription periods with its payment")
    @GetMapping("/{publicId}")
    public SubscriptionResponse get(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID publicId) {
        return mySubscriptionService.get(me.userId(), publicId);
    }

    @Operation(summary = "Cancel my unpaid purchase (409 SUBSCRIPTION_NOT_CANCELLABLE once it is paid)")
    @PostMapping("/{publicId}/cancel")
    public SubscriptionResponse cancel(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID publicId) {
        return purchaseService.cancelUnpaid(me.userId(), publicId);
    }
}
