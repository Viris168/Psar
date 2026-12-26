package com.psar.ai.service.tool;

import com.psar.catalog.dto.response.ProductResponse;
import com.psar.catalog.service.ProductService;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/** Explicit storefront searches can be answered directly without sending product data to a model. */
@Service
public final class CatalogSearch {
    public static final String NAME = "searchPublicProducts";
    private static final Pattern COMMAND = Pattern.compile(
            "(?iu)^(?:find products?|search products?|ស្វែងរកទំនិញ|ស្វែងរកផលិតផល)(?:[\\s:]+(.*))?$");
    private final Tool<String,List<ProductResponse>> search;

    public CatalogSearch(Actor.Resolver resolver, ProductService products) {
        search = Tool.guarded(resolver, Actor.Capability.PRODUCTS, (actor, term) ->
                products.searchPublic(new ProductService.PublicFilter(null,term,null,null,null,"NAME"),
                        0,5).content());
    }

    public static Optional<String> term(String text) {
        var match = COMMAND.matcher(text);
        if (!match.matches()) return Optional.empty();
        return Optional.of(match.group(1) == null ? "" : match.group(1).strip());
    }

    public String answer(Actor actor, String term, String language) {
        boolean khmer = "km".equals(language);
        if (term.isBlank() || term.codePointCount(0,term.length()) > 100) {
            return khmer ? "សូមបញ្ចូលឈ្មោះទំនិញ ឬ SKU រហូតដល់ ១០០ តួអក្សរ។"
                    : "Enter a product name or SKU of up to 100 characters.";
        }
        var rows = search.execute(actor,term);
        if (rows.isEmpty()) return khmer ? "រកមិនឃើញទំនិញទេ។" : "No matching products found.";
        var result = new StringBuilder(khmer ? "លទ្ធផលស្វែងរក" : "Catalog results");
        for (var row : rows) {
            String name = khmer && row.nameKh() != null && !row.nameKh().isBlank() ? row.nameKh() : row.name();
            String stock = row.inStock() ? (khmer ? "មានស្តុក" : "in stock")
                    : (khmer ? "អស់ស្តុក" : "out of stock");
            result.append(String.format(Locale.ROOT,"\n%s — $%.2f / %s — %s",name,row.sellPrice(),row.unit(),stock));
        }
        return result.toString();
    }
}
