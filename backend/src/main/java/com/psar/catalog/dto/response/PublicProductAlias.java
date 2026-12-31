package com.psar.catalog.dto.response;

/** Public storefront identity only, without prices, stock, supplier or internal IDs. */
public record PublicProductAlias(String sku,String name,String nameKh) {}
