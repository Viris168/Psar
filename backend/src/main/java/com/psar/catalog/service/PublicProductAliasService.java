package com.psar.catalog.service;

import com.psar.catalog.dto.response.PublicProductAlias;
import com.psar.catalog.repository.ProductRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;

/** A bounded exact-phrase lookup against authoritative active storefront products.
 * No approximate translation or category-to-model inference is permitted.
 */
@Service
public class PublicProductAliasService {
    private static final Pattern WORD=Pattern.compile("[\\p{L}\\p{N}\\p{M}]+(?:[-.][\\p{L}\\p{N}\\p{M}]+)*");
    private static final Pattern KHMER=Pattern.compile("[\\u1780-\\u17ff]+");
    private static final Pattern CLUSTER=Pattern.compile("\\X");
    private static final int MAX_PHRASES=4000;
    private final ProductRepository products;

    public PublicProductAliasService(ProductRepository products) { this.products=products; }

    @Transactional(readOnly=true, timeout=2)
    public List<PublicProductAlias> find(String query) {
        var phrases=phrases(query);
        if (phrases.isEmpty()) return List.of();
        // One bounded read rather than one catalog search per token or a full catalog
        // download. The extra row means the AI can fail closed on too many matches.
        return products.findPublicAliases(phrases,PageRequest.of(0,101));
    }

    static Set<String> phrases(String query) {
        String text=Normalizer.normalize(query,Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
        if (text.codePointCount(0,text.length())>320) return Set.of();
        var result=new LinkedHashSet<String>();
        var words=WORD.matcher(text).results().toList();
        for (int i=0;i<words.size();i++) {
            for (int j=i;j<words.size() && j<i+8;j++) {
                if (j>i && !text.substring(words.get(j-1).end(),words.get(j).start()).matches("\\s+"))
                    break;
                String phrase=text.substring(words.get(i).start(),words.get(j).end());
                if (phrase.length()>150) break;
                if (phrase.length()>=2) result.add(phrase);
            }
        }
        // Khmer does not require spaces between words. Enumerate bounded grapheme
        // spans of Khmer runs, not arbitrary substrings cutting combining marks.
        for (var run:KHMER.matcher(text).results().toList()) {
            var clusters=CLUSTER.matcher(run.group()).results().toList();
            for (int i=0;i<clusters.size();i++) {
                for (int j=i;j<clusters.size() && j<i+32;j++) {
                    String phrase=run.group().substring(clusters.get(i).start(),clusters.get(j).end());
                    if (phrase.length()>150) break;
                    if (phrase.length()>=2) result.add(phrase);
                    if (result.size()>MAX_PHRASES) return Set.of();
                }
            }
        }
        return Set.copyOf(result);
    }
}
