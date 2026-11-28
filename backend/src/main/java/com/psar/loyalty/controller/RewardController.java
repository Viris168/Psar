package com.psar.loyalty.controller;

import com.psar.common.security.AuthenticatedUser;
import com.psar.common.web.PageResponse;
import com.psar.loyalty.dto.response.RedeemResponse;
import com.psar.loyalty.dto.response.RewardResponse;
import com.psar.loyalty.service.RedemptionService;
import com.psar.loyalty.service.RewardService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** The rewards catalog (no login: /api/public/** is open in SecurityConfig) and redeeming (customers). */
@Tag(name = "Rewards")
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class RewardController {

    private final RewardService rewardService;
    private final RedemptionService redemptionService;

    @Operation(summary = "Active rewards, cheapest first (out of stock ones have inStock = false)")
    @GetMapping("/public/rewards")
    public PageResponse<RewardResponse> list(@ParameterObject @PageableDefault(size = 20) Pageable pageable) {
        return rewardService.listActive(pageable);
    }

    @Operation(summary = "Redeem a reward with my points: returns the voucher code to use at checkout "
            + "(409 INSUFFICIENT_POINTS / REWARD_OUT_OF_STOCK)")
    @PostMapping("/rewards/{publicId}/redeem")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('CUSTOMER')")
    public RedeemResponse redeem(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID publicId) {
        return redemptionService.redeem(me.userId(), publicId);
    }
}
