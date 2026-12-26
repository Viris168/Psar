package com.psar.order.controller;

import com.psar.order.dto.request.ReportGrouping;
import com.psar.order.dto.request.ReportRange;
import com.psar.order.dto.response.SalesReportResponse;
import com.psar.order.service.SalesReportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

@Tag(name = "Admin - reports")
@RestController
@RequestMapping("/api/admin/reports")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
@RequiredArgsConstructor
public class AdminSalesReportController {

    private final SalesReportService salesReportService;

    @Operation(summary = "Delivered orders and USD revenue for 1–366 inclusive Cambodia calendar days")
    @GetMapping("/sales")
    public SalesReportResponse sales(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam ReportGrouping groupBy) {
        return salesReportService.sales(new ReportRange(from, to), groupBy);
    }
}
