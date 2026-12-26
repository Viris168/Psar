package com.psar.ai.service.tool;

import com.psar.catalog.dto.response.ProductResponse;
import com.psar.catalog.service.ProductService;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/** Explicit storefront searches can be answered directly without sending product data to a model. */
@Service
public final class CatalogSearch {
    private static final Pattern COMMAND = Pattern.compile(
            "(?iu)^(?:find products?|search products?|show me products|search for|find|ស្វែងរកទំនិញ|ស្វែងរកផលិតផល)(?:[\\s:]+(.*))?$");
    private final Tool<ProductService.PublicFilter,List<ProductResponse>> search;

    public CatalogSearch(Actor.Resolver resolver, ProductService products) {
        search = Tool.guarded(resolver, Actor.Capability.PRODUCTS, (actor, term) ->
                products.searchPublic(term,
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
        ProductService.PublicFilter filter;
        try {
            filter = filters(term);
        } catch (IllegalArgumentException invalid) {
            return khmer ? "សូមពិនិត្យតម្លៃ និងប្រភេទទំនិញ។" : "Check category, min and max prices and stock filters.";
        }
        var rows = search.execute(actor,filter);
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

    static ProductService.PublicFilter filters(String text) {
        String category = null;
        BigDecimal min = null, max = null;
        Boolean stock = null;
        var name = new java.util.StringJoiner(" ");
        String normalized = text.replaceAll("(?i)\\bin stock\\b|មានស្តុក","stock=true")
                .replaceAll("(?i)(?:up to|អតិបរមា) +\\$?([0-9.]+)","max=$1")
                .replaceAll("(?i)(?:under|ក្រោម) +\\$?([0-9.]+)","under=$1")
                .replaceAll("(?i)(?:at least|ចាប់ពី) +\\$?([0-9.]+)","min=$1");
        for (String part : normalized.split("\\s+")) {
            if (!part.contains("=")) { name.add(part); continue; }
            String[] kv = part.split("=",2);
            String value = kv[1].toLowerCase(Locale.ROOT);
            switch (kv[0].toLowerCase(Locale.ROOT)) {
                case "category" -> {
                    if (category != null || !value.matches("[a-z0-9-]{1,80}")) throw new IllegalArgumentException();
                    category = value;
                }
                case "stock" -> {
                    if (stock != null || !value.matches("true|false")) throw new IllegalArgumentException();
                    stock = Boolean.valueOf(value);
                }
                case "min", "max", "under" -> {
                    if (!value.matches("[0-9]{1,10}([.][0-9]{1,2})?")) throw new IllegalArgumentException();
                    if (kv[0].equalsIgnoreCase("min") && min==null) min = new BigDecimal(value);
                    else if (kv[0].equalsIgnoreCase("max") && max==null) max = new BigDecimal(value);
                    else if (kv[0].equalsIgnoreCase("under") && max==null)
                        max = new BigDecimal(value).subtract(new BigDecimal("0.01"));
                    else throw new IllegalArgumentException();
                }
                default -> throw new IllegalArgumentException();
            }
        }
        if (max!=null && (max.signum()<0 || min!=null && min.compareTo(max)>0)) throw new IllegalArgumentException();
        return new ProductService.PublicFilter(category,name.length()==0 ? null : name.toString(),min,max,stock,"NAME");
    }
}
