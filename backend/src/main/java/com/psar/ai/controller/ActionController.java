package com.psar.ai.controller;

import com.psar.ai.config.AiProperties;
import com.psar.catalog.service.ProductService;
import com.psar.common.exception.BadRequestException;
import com.psar.common.exception.ForbiddenException;
import com.psar.inventory.service.SupplierService;
import org.springframework.data.domain.PageRequest;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.psar.ai.service.action.Proposals.Decisions.Cost;
import com.psar.ai.service.action.Proposals.Summary;
import com.psar.ai.service.action.PurchaseActions;
import com.psar.ai.service.tool.Actor;
import com.psar.common.security.AuthenticatedUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/chat/actions")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
@RequiredArgsConstructor
public class ActionController {
    private final PurchaseActions actions;
    private final Actor.Resolver actors;
    private final SupplierService suppliers;
    private final ProductService products;
    private final AiProperties ai;

    public record Option(UUID id,String name) {}

    @GetMapping("/choices")
    public List<Option> choices(@AuthenticationPrincipal AuthenticatedUser me,
                                @RequestParam String kind, @RequestParam(defaultValue="") String q) {
        if (!ai.enabled() || !actors.requireActive(me.userId()).allows(Actor.Capability.PURCHASE_PROPOSAL))
            throw new ForbiddenException("Tool unavailable");
        if (q.length()>100) throw new BadRequestException("Query too long");
        return switch (kind) {
            case "supplier" -> suppliers.list(q,true,PageRequest.of(0,20))
                    .content().stream().map(s -> new Option(s.publicId(),s.name())).toList();
            case "product" -> products.searchAdmin(new ProductService.AdminFilter(
                    q,null,null,true,"NAME"),0,20).content().stream()
                    .map(p -> new Option(p.publicId(),p.name()+" · "+p.sku())).toList();
            default -> throw new BadRequestException("Unknown option type");
        };
    }

    public record Price(@NotNull UUID productId, @NotNull @DecimalMin("0.00") @Digits(integer=10,fraction=2) BigDecimal unitCost) {
        @JsonAnySetter public void unknown(String key,Object value) { throw new IllegalArgumentException("Unexpected field"); }
    }
    public record Confirmation(@NotEmpty @Size(max=20) List<@Valid @NotNull Price> costs) {
        @JsonAnySetter public void unknown(String key,Object value) { throw new IllegalArgumentException("Unexpected field"); }
    }

    @GetMapping
    public List<PurchaseActions.Review> waiting(@AuthenticationPrincipal AuthenticatedUser me) {
        return actions.waiting(me.userId());
    }

    @PostMapping("/{id}/confirm")
    public Summary confirm(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID id,
                           @Valid @RequestBody Confirmation confirmation) {
        return actions.confirm(actors.requireActive(me.userId()),id,confirmation.costs().stream()
                .map(c -> new Cost(c.productId(),c.unitCost())).toList());
    }

    @PostMapping("/{id}/reject")
    public Summary reject(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID id) {
        return actions.reject(actors.requireActive(me.userId()),id);
    }
}
