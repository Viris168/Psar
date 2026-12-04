package com.psar.catalog.service;

import com.psar.catalog.dto.response.ProductResponse;
import com.psar.catalog.entity.Product;
import com.psar.catalog.repository.ProductRepository;
import com.psar.catalog.repository.FavoriteRepository;
import com.psar.common.exception.BusinessRuleException;
import com.psar.common.exception.NotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/** The customer's saved products. Only products visible in the store are listed or can be saved. */
@Service
@RequiredArgsConstructor
public class FavoriteService {

    public static final int MAX_ITEMS = 200;

    private final FavoriteRepository favoriteRepository;
    private final ProductRepository productRepository;
    private final ProductService productService;

    /** Most recently saved first, as storefront cards (current price and stock state). */
    @Transactional(readOnly = true)
    public List<ProductResponse> list(Long userId) {
        return productService.storeCards(favoriteRepository.findProductIds(userId));
    }

    /** Saves a product (saving it again does nothing). 404 if it isn't in the store; 422 past {@value #MAX_ITEMS}. */
    @Transactional
    public void add(Long userId, UUID productPublicId) {
        Product product = productRepository.findWithCategoryByPublicId(productPublicId)
                .filter(ProductService::visibleInStore)
                .orElseThrow(() -> NotFoundException.of("Product"));
        if (favoriteRepository.countByUserId(userId) >= MAX_ITEMS) {
            throw new BusinessRuleException("Favorites hold at most " + MAX_ITEMS + " products");
        }
        favoriteRepository.addIfMissing(userId, product.getId());
    }

    /** Removes a saved product; one that isn't saved (or doesn't exist) is not an error. */
    @Transactional
    public void remove(Long userId, UUID productPublicId) {
        productRepository.findByPublicId(productPublicId)
                .ifPresent(product -> favoriteRepository.remove(userId, product.getId()));
    }
}
