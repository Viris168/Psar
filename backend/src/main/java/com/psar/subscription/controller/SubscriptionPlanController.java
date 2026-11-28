package com.psar.subscription.controller;

import com.psar.subscription.dto.response.SubscriptionPlanResponse;
import com.psar.subscription.service.SubscriptionPlanService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** The plans on sale (no login: /api/public/** is open in SecurityConfig). */
@Tag(name = "Subscriptions")
@RestController
@RequestMapping("/api/public/subscription-plans")
@RequiredArgsConstructor
public class SubscriptionPlanController {

    private final SubscriptionPlanService planService;

    @Operation(summary = "Active subscription plans with their price per month (yearly ÷ 12)")
    @GetMapping
    public List<SubscriptionPlanResponse> list() {
        return planService.listActive();
    }
}
