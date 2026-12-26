package com.psar.order.service;

import com.psar.catalog.service.CatalogReferenceService;
import com.psar.common.web.PageResponse;
import com.psar.order.dto.request.ReportRange;
import com.psar.order.dto.response.DeliveryTypeReportResponse;
import com.psar.order.dto.response.ProvinceReportResponse;
import com.psar.order.dto.response.TopProductResponse;
import com.psar.order.repository.BreakdownRepository;
import com.psar.order.repository.BreakdownRepository.ProductSales;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class BreakdownService {
    private final BreakdownRepository repository;
    private final CatalogReferenceService catalog;

    public PageResponse<TopProductResponse> topProducts(ReportRange range, Pageable page) {
        long total = repository.productCount(range);
        if (page.getOffset() >= total) {
            return PageResponse.from(new PageImpl<>(List.of(), page, total));
        }
        var sales = repository.products(range, page);
        var ids = sales.stream().map(ProductSales::productId).toList();
        var publicIds = new HashMap<Long, UUID>();
        // Large ties can exceed PostgreSQL's bind parameter limit.
        for (int start = 0; start < ids.size(); start += 1000) {
            catalog.productsByIds(ids.subList(start, Math.min(start + 1000, ids.size())))
                    .forEach(product -> publicIds.put(product.id(), product.publicId()));
        }
        long skipWithinTie = page.getOffset() + 1 - sales.getFirst().firstPosition();
        var rows = sales.stream()
                .map(sale -> new TopProductResponse(publicIds.get(sale.productId()), sale.name(), sale.unitsSold()))
                .sorted(Comparator.comparingLong(TopProductResponse::unitsSold).reversed()
                        .thenComparing(product -> product.productId().toString()))
                .skip(skipWithinTie).limit(page.getPageSize()).toList();
        return PageResponse.from(new PageImpl<>(rows, page, total));
    }

    public PageResponse<ProvinceReportResponse> provinces(ReportRange range, Pageable page) {
        return repository.provinces(range, page);
    }

    public PageResponse<DeliveryTypeReportResponse> deliveryTypes(ReportRange range, Pageable page) {
        return repository.deliveryTypes(range, page);
    }
}
