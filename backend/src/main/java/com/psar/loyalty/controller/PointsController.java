package com.psar.loyalty.controller;

import com.psar.common.security.AuthenticatedUser;
import com.psar.common.web.PageResponse;
import com.psar.loyalty.dto.response.MyPointsResponse;
import com.psar.loyalty.dto.response.PointTransactionResponse;
import com.psar.loyalty.service.PointsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Points")
@RestController
@RequestMapping("/api/points")
@PreAuthorize("hasRole('CUSTOMER')")
@RequiredArgsConstructor
public class PointsController {

    private final PointsService pointsService;

    @Operation(summary = "My points balance, and what expires in the next 30 days")
    @GetMapping
    public MyPointsResponse myPoints(@AuthenticationPrincipal AuthenticatedUser me) {
        return pointsService.myPoints(me.userId());
    }

    @Operation(summary = "My points history, newest first")
    @GetMapping("/transactions")
    public PageResponse<PointTransactionResponse> myTransactions(@AuthenticationPrincipal AuthenticatedUser me,
                                                                 @ParameterObject Pageable pageable) {
        return pointsService.myTransactions(me.userId(), pageable);
    }
}
