package com.psar.order.controller;

import com.psar.common.web.PageResponse;
import com.psar.order.dto.request.ReportRange;
import com.psar.order.dto.response.DeliveryTypeReportResponse;
import com.psar.order.dto.response.ProvinceReportResponse;
import com.psar.order.dto.response.TopProductResponse;
import com.psar.order.service.BreakdownService;
import io.swagger.v3.oas.annotations.Operation;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/admin/reports")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
@RequiredArgsConstructor
public class BreakdownController {
    private final BreakdownService service;

    @Operation(summary = "Top products by paid units delivered")
    @GetMapping("/top-products")
    public PageResponse<TopProductResponse> topProducts(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @ParameterObject @PageableDefault(size = 20) Pageable pageable) {
        return service.topProducts(new ReportRange(from, to), pageable);
    }

    @Operation(summary = "Delivered orders by province")
    @GetMapping("/by-province")
    public PageResponse<ProvinceReportResponse> provinces(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @ParameterObject @PageableDefault(size = 20) Pageable pageable) {
        return service.provinces(new ReportRange(from, to), pageable);
    }

    @Operation(summary = "Delivered orders by delivery type")
    @GetMapping("/by-delivery-type")
    public PageResponse<DeliveryTypeReportResponse> deliveryTypes(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @ParameterObject @PageableDefault(size = 20) Pageable pageable) {
        return service.deliveryTypes(new ReportRange(from, to), pageable);
    }
}
