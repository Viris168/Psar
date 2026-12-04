package com.psar.catalog.controller;

import com.psar.catalog.dto.response.ProductResponse;
import com.psar.catalog.service.FavoriteService;
import com.psar.common.security.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** The customer's own favorites. */
@Tag(name = "Favorites")
@RestController
@RequestMapping("/api/favorites")
@PreAuthorize("hasRole('CUSTOMER')")
@RequiredArgsConstructor
public class FavoriteController {

    private final FavoriteService favoriteService;

    @Operation(summary = "My saved products, most recently saved first (inactive products are left out)")
    @GetMapping
    public List<ProductResponse> list(@AuthenticationPrincipal AuthenticatedUser me) {
        return favoriteService.list(me.userId());
    }

    @Operation(summary = "Save a product (saving it again does nothing; max 200)")
    @PutMapping("/{productPublicId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void add(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID productPublicId) {
        favoriteService.add(me.userId(), productPublicId);
    }

    @Operation(summary = "Remove a saved product (removing one that isn't saved does nothing)")
    @DeleteMapping("/{productPublicId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID productPublicId) {
        favoriteService.remove(me.userId(), productPublicId);
    }
}
