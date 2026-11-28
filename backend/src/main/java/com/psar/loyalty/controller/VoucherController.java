package com.psar.loyalty.controller;

import com.psar.common.security.AuthenticatedUser;
import com.psar.common.web.PageResponse;
import com.psar.loyalty.dto.response.VoucherResponse;
import com.psar.loyalty.entity.RedemptionStatus;
import com.psar.loyalty.service.RedemptionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Vouchers")
@RestController
@RequestMapping("/api/vouchers")
@PreAuthorize("hasRole('CUSTOMER')")
@RequiredArgsConstructor
public class VoucherController {

    private final RedemptionService redemptionService;

    @Operation(summary = "My vouchers, newest first (status AVAILABLE = still usable; sort parameter is ignored)")
    @GetMapping
    public PageResponse<VoucherResponse> list(@AuthenticationPrincipal AuthenticatedUser me,
                                              @RequestParam(required = false) RedemptionStatus status,
                                              @ParameterObject @PageableDefault(size = 20) Pageable pageable) {
        return redemptionService.listMine(me.userId(), status, pageable);
    }
}
