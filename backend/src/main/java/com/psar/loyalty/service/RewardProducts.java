package com.psar.loyalty.service;

import com.psar.catalog.dto.response.ProductReference;
import com.psar.catalog.service.CatalogReferenceService;
import com.psar.loyalty.dto.response.RewardProductResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * The products of FREE_PRODUCT rewards and vouchers, through the catalog's service: internal ids in the loyalty
 * tables, public references in the API. Batches, so a page has no N+1.
 */
@Component
@RequiredArgsConstructor
class RewardProducts {

    private final CatalogReferenceService catalogReferenceService;

    /** The internal id of the product with this public id, if it exists. */
    Optional<Long> idOf(UUID publicId) {
        return catalogReferenceService.productsByPublicIds(Set.of(publicId)).stream()
                .map(ProductReference::id).findFirst();
    }

    /**
     * Public references by internal id; nulls in {@code ids} are skipped. The map accepts {@code get(null)}
     * (→ null), so callers can look up a reward without a product directly.
     */
    Map<Long, RewardProductResponse> describe(Collection<Long> ids) {
        Set<Long> wanted = ids.stream().filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, RewardProductResponse> products = new HashMap<>();
        if (!wanted.isEmpty()) {
            catalogReferenceService.productsByIds(wanted).forEach(p ->
                    products.put(p.id(), new RewardProductResponse(p.publicId(), p.slug(), p.name())));
        }
        return products;
    }

    RewardProductResponse describe(Long id) {
        return id == null ? null : describe(List.of(id)).get(id);
    }
}
