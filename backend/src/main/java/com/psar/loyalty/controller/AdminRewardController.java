package com.psar.loyalty.controller;

import com.psar.common.security.AuthenticatedUser;
import com.psar.common.web.PageResponse;
import com.psar.loyalty.dto.request.RewardRequest;
import com.psar.loyalty.dto.response.AdminRewardResponse;
import com.psar.loyalty.entity.RewardType;
import com.psar.loyalty.service.AdminRewardService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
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

@Tag(name = "Admin - rewards")
@RestController
@RequestMapping("/api/admin/rewards")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminRewardController {

    private final AdminRewardService adminRewardService;

    @Operation(summary = "List rewards (active and inactive); newest first by default")
    @GetMapping
    public PageResponse<AdminRewardResponse> list(
            @RequestParam(required = false) Boolean active,
            @RequestParam(required = false) RewardType type,
            @Parameter(description = "Part of the name") @RequestParam(required = false) String q,
            @ParameterObject Pageable pageable) {
        return adminRewardService.list(active, type, q, pageable);
    }

    @Operation(summary = "Get one reward")
    @GetMapping("/{publicId}")
    public AdminRewardResponse get(@PathVariable UUID publicId) {
        return adminRewardService.get(publicId);
    }

    @Operation(summary = "Create a reward (FREE_PRODUCT needs productId, DISCOUNT_VOUCHER discountAmount)")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AdminRewardResponse create(@Valid @RequestBody RewardRequest request,
                                      @AuthenticationPrincipal AuthenticatedUser me) {
        return adminRewardService.create(request, me.userId());
    }

    @Operation(summary = "Replace a reward's fields (vouchers already redeemed keep the old terms; "
            + "empty stock = unlimited)")
    @PutMapping("/{publicId}")
    public AdminRewardResponse update(@PathVariable UUID publicId, @Valid @RequestBody RewardRequest request) {
        return adminRewardService.update(publicId, request);
    }

    @Operation(summary = "Deactivate a reward (soft; set active = true with PUT to restore it)")
    @DeleteMapping("/{publicId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deactivate(@PathVariable UUID publicId) {
        adminRewardService.deactivate(publicId);
    }
}
