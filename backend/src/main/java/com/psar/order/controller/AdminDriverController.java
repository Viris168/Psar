package com.psar.order.controller;

import com.psar.order.dto.response.DriverResponse;
import com.psar.order.service.orders.DriverService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "Admin - orders")
@RestController
@RequestMapping("/api/admin/drivers")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER','STAFF')")
@RequiredArgsConstructor
public class AdminDriverController {

    private final DriverService driverService;

    @Operation(summary = "Active drivers (STAFF with position Driver) to assign CITY orders to, with orders out now")
    @GetMapping
    public List<DriverResponse> list() {
        return driverService.list();
    }
}
