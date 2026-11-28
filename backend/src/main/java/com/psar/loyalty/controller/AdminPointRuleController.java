package com.psar.loyalty.controller;

import com.psar.common.web.PageResponse;
import com.psar.loyalty.dto.request.PointRuleRequest;
import com.psar.loyalty.dto.response.PointRuleResponse;
import com.psar.loyalty.service.AdminPointRuleService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;

@Tag(name = "Admin - point rules")
@RestController
@RequestMapping("/api/admin/point-rules")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminPointRuleController {

    private final AdminPointRuleService adminPointRuleService;

    @Operation(summary = "List point rules (active and inactive), lowest minimum first")
    @GetMapping
    public PageResponse<PointRuleResponse> list(@ParameterObject Pageable pageable) {
        return adminPointRuleService.list(pageable);
    }

    @Operation(summary = "Create a point rule (minAmount unique: 409)")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public PointRuleResponse create(@Valid @RequestBody PointRuleRequest request) {
        return adminPointRuleService.create(request);
    }

    @Operation(summary = "Replace a point rule's fields; the rule is identified by its current minAmount")
    @PutMapping("/{minAmount}")
    public PointRuleResponse update(
            @Parameter(description = "The rule's current minAmount, e.g. 50.00") @PathVariable BigDecimal minAmount,
            @Valid @RequestBody PointRuleRequest request) {
        return adminPointRuleService.update(minAmount, request);
    }

    @Operation(summary = "Deactivate a point rule (soft; set active = true with PUT to restore it)")
    @DeleteMapping("/{minAmount}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deactivate(@PathVariable BigDecimal minAmount) {
        adminPointRuleService.deactivate(minAmount);
    }
}
