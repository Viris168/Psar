package com.psar.order.service;

import com.psar.catalog.dto.response.ProductReference;
import com.psar.catalog.service.CatalogReferenceService;
import com.psar.order.dto.response.TopProductResponse;
import com.psar.order.repository.BreakdownRepository;
import com.psar.order.repository.BreakdownRepository.ProductSales;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;

import java.util.List;
import java.util.UUID;

import static com.psar.support.ReportFixtures.BOTH;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class BreakdownServiceTest {
    private final BreakdownRepository repository = mock(BreakdownRepository.class);
    private final CatalogReferenceService catalog = mock(CatalogReferenceService.class);
    private final BreakdownService service = new BreakdownService(repository, catalog);

    @Test
    void topProducts_pageStartsWithinTie_usesUnsignedUuidOrderAndSnapshot() {
        var page = PageRequest.of(1, 2);
        var high = UUID.fromString("ffffffff-0000-0000-0000-000000000000");
        var low = UUID.fromString("00000000-0000-0000-0000-000000000001");
        var last = UUID.fromString("00000000-0000-0000-0000-000000000002");
        when(repository.productCount(BOTH)).thenReturn(4L);
        when(repository.products(BOTH, page)).thenReturn(List.of(
                new ProductSales(1, "High", 5, 2), new ProductSales(2, "Low", 5, 2),
                new ProductSales(3, "Last", 1, 4)));
        when(catalog.productsByIds(List.of(1L, 2L, 3L))).thenReturn(List.of(
                new ProductReference(2L, low, "low", "Renamed"),
                new ProductReference(3L, last, "last", "Renamed"),
                new ProductReference(1L, high, "high", "Renamed")));

        var result = service.topProducts(BOTH, page);

        assertThat(result.content()).containsExactly(new TopProductResponse(high, "High", 5),
                new TopProductResponse(last, "Last", 1));
        assertThat(result.totalPages()).isEqualTo(2);
    }

    @Test
    void topProducts_beyondLastPage_preservesCountWithoutCatalogLookup() {
        when(repository.productCount(BOTH)).thenReturn(3L);
        var result = service.topProducts(BOTH, PageRequest.of(2, 2));
        assertThat(result.content()).isEmpty();
        assertThat(result.totalElements()).isEqualTo(3);
        verifyNoInteractions(catalog);
    }
}
