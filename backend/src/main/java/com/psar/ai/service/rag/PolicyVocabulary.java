package com.psar.ai.service.rag;

import com.psar.catalog.dto.response.CategoryTreeResponse;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;

/** Bilingual storefront terms for lexical retrieval. No document IDs, policy values or page labels. */
public final class PolicyVocabulary {
    private PolicyVocabulary() {}

    // Whole tokens in English. Khmer product names often touch the surrounding words.
    private record Concept(Set<String> words, Pattern pattern, boolean catalog, Pattern ignored, String english) {
        Concept(Set<String> words, Pattern pattern, boolean catalog) { this(words,pattern,catalog,null,""); }
        Concept(String words, String phrase) { this(Set.of(words.split(" ")), Pattern.compile(phrase),false,null,words.split(" ")[0]); }
        Concept(String words, String phrase, Pattern ignored) {
            this(Set.of(words.split(" ")),Pattern.compile(phrase),false,ignored,words.split(" ")[0]);
        }

        boolean present(Set<String> tokens, String text) {
            if (ignored!=null) {
                // Match compound expressions before their component words.
                text=ignored.matcher(text).replaceAll(" ");
                tokens=new HashSet<>(PolicyText.terms(text));
            }
            return (!catalog && !Collections.disjoint(tokens, words)) || pattern.matcher(text).find();
        }
    }

    // A mixed-case trade name can be a literal identifier even without a catalog entry.
    // Require an internal lower-to-upper transition and a full token, never a substring.
    private static final Pattern TRADE_NAME = Pattern.compile(
            "(?<![a-zA-Z0-9.-])[a-zA-Z]*[a-z][A-Z][a-zA-Z]+(?![a-zA-Z0-9-]|[.][a-zA-Z0-9])");

    private static final List<Concept> PRODUCTS = List.of(
            new Concept("laptop laptops notebook notebooks", "កុំព្យូទ័រយួរដៃ|ឡេបថប"),
            new Concept("phone phones smartphone smartphones", "ទូរស័ព្ទ"),
            new Concept("tablet tablets", "ថេប្លេត"),
            new Concept("headphone headphones earphones headset headsets", "កាស(?![\\p{M}]|[ក-អ](?!(?:ឥតខ្សែ|ស្តាប់|ស្ដាប់|បាន|មាន|នេះ|នោះ|វិញ|សម្រាប់|របស់|ធានា)))"),
            new Concept("camera cameras", "ម៉ាស៊ីនថត|កាមេរ៉ា"),
            new Concept("monitor monitors", "អេក្រង់"),
            new Concept("keyboard keyboards", "ក្ដារចុច|ក្តារចុច"),
            new Concept("printer printers", "ម៉ាស៊ីនបោះពុម្ព"),
            new Concept("charger chargers", "ឆ្នាំងសាក"),
            new Concept("watch watches smartwatch smartwatches", "នាឡិកាដៃ"),
            new Concept("bike bikes bicycle bicycles", "(?<!ម៉ូតូ)កង់(?![\\p{M}]|[ក-អ](?!(?:បាន|មាន|នេះ|នោះ|វិញ|សម្រាប់|របស់|តើ|ធានា)))"),
            new Concept("desk desks", "(?<!វត្)តុ(?![\\p{M}]|[ក-អ](?!(?:បាន|មាន|នេះ|នោះ|វិញ|សម្រាប់|របស់|តើ|ធានា)))"),
            new Concept("chair chairs", "កៅអី"),
            new Concept("fan fans", "កង្ហារ"),
            new Concept("refrigerator refrigerators fridge fridges", "ទូទឹកកក"),
            new Concept("shoe shoes", "ស្បែកជើង"),
            new Concept("backpack backpacks", "កាបូបស្ពាយ"));

    /** Only a fixed public vocabulary term may leave the order tool. */
    public static Optional<String> publicProduct(String name) {
        if (name==null) return Optional.empty();
        var tokens=new HashSet<>(PolicyText.terms(name));
        var matches=PRODUCTS.stream().filter(c->c.present(tokens,name)).toList();
        if (matches.size()!=1) return Optional.empty();
        return matches.getFirst().words().stream().sorted().findFirst();
    }

    private static final String KHMER_GAP = "[\\s\\u200B]*";
    private static final String FREE_PHRASE =
            "(?iu)\\b(?:free of charge|(?:at )?no (?:additional |extra )?(?:costs?|charges?|fees?)"
                    +"|without (?:a |any )?(?:fees?|charges?))\\b"
                    +"|(?:ឥត|មិន)"+KHMER_GAP+"គិត"+KHMER_GAP+"ថ្លៃ"
                    +"|ឥត"+KHMER_GAP+"ថ្លៃ"
                    +"|មិន"+KHMER_GAP+"(?:បាច់"+KHMER_GAP+")?បង់"+KHMER_GAP+"ថ្លៃ";
    // A payment verb plus the price of the goods describes paying for an item.
    // Keep explicit delivery, service, processing and other fees in the query.
    private static final Pattern NON_FEE = Pattern.compile(FREE_PHRASE
            +"|(?:ទូទាត់|បង់)"+KHMER_GAP+"ថ្លៃ"+KHMER_GAP
            +"(?=(?:ទំនិញ|ផលិតផល|របស់|ទិញ|តាម|ដោយ|[A-Za-z]+[.-]?[0-9]))"
            +"|\\bcharged?\\s+(?:my|the|a)\\s+(?:(?:credit|debit)\\s+)?card\\b");
    static String withoutPaymentAndFreePhrases(String text) {
        return NON_FEE.matcher(text).replaceAll(" ");
    }

    private static final List<Concept> TOPICS = List.of(
            new Concept("return returns returning returned", "បង្វិល(?!ប្រាក់)|ប្រគល់ត្រឡប់|ប្រគល់.{0,60}?វិញ"),
            new Concept("warranty warranties guarantee guarantees", "ធានា"),
            new Concept("refund refunds refunded", "សងប្រាក់|បង្វិលប្រាក់"),
            new Concept("exchange exchanges exchanging replacement", "ដូរទំនិញ|ប្តូរ|ប្ដូរ"),
            new Concept("shipping", "គោលការណ៍ដឹកជញ្ជូន|វិធានដឹកជញ្ជូន"),
            new Concept("carrier carriers courier couriers pickup collection", "ក្រុមហ៊ុន.{0,32}ទទួលយក|ក្រុមហ៊ុនដឹកជញ្ជូន"),
            new Concept("repair repairs repairing repaired", "ជួសជុល"),
            new Concept("free complimentary", FREE_PHRASE),
            new Concept("fee fees cost costs charge charges surcharge surcharges", "ថ្លៃ|ចំណាយ",
                    NON_FEE));

    /** Names are supplied by the active public catalog, never inferred from the question. */
    record Alias(String sku,String name,String nameKh) {
        private Concept concept() {
            var names=new LinkedHashSet<String>();
            for (String value: Arrays.asList(sku,name,nameKh)) {
                if (value==null) continue;
                String normalized=Normalizer.normalize(value.strip(),Normalizer.Form.NFC);
                if (normalized.length()>=2 && normalized.length()<=150) names.add(normalized);
            }
            String regex=names.stream().map(PolicyVocabulary::literalName)
                    .reduce((a,b)->a+"|"+b).orElse("(?!)");
            var words=new LinkedHashSet<String>();
            for (String value:names) words.addAll(PolicyText.terms(value));
            return new Concept(Set.copyOf(words),Pattern.compile(regex),true);
        }
    }

    private static String literalName(String value) {
        if (PolicyText.khmer(value)) {
            // Khmer has no mandatory word spaces. Avoid matching inside a grapheme and
            // reject unexpectedly embedded short aliases rather than guessing the segment.
            String suffix=value.codePointCount(0,value.length())<4
                    ?"(?![\\p{M}]|[ក-អ](?!(?:បាន|មាន|នេះ|នោះ|វិញ|សម្រាប់|របស់|ធានា)))"
                    :"(?![\\p{M}])";
            return "(?<!្)"+Pattern.quote(value)+suffix;
        }
        return "(?iu:(?<![\\p{L}\\p{N}.-])"+Pattern.quote(value)+"(?![\\p{L}\\p{N}-]|[.][\\p{L}\\p{N}]))";
    }

    private static final Pattern LATIN=Pattern.compile("[a-zA-Z0-9]+(?:[.-][a-zA-Z0-9]+)*");
    private record Facet(Pattern pattern,String english) {
        Facet(String phrase,String english) { this(Pattern.compile(phrase),english); }
    }
    private static final List<Facet> FACETS=List.of(
            new Facet("ប៉ុន្មានថ្ងៃ|កាលកំណត់","deadline days"),
            new Facet("ប៉ុន្មានខែ","duration months"),
            new Facet("ភ្ជាប់អ្វី|យកអ្វី","required items"),
            new Facet("ប្[ដត]ូរ *អេក្រង់","replaced screen"),
            new Facet("ស្លាកលេខស៊េរី","serial label"),
            new Facet("បាត់","missing"),
            new Facet("ឌុយភ្លើង","plug"),
            new Facet("កែប្រែ|កែឌុយ","modified"),
            new Facet("ឯកសារ","document"),
            new Facet("វិក្កយបត្រ","invoice"),
            new Facet("កាតឥណពន្ធ","debit card"),
            new Facet("អនុម័ត","approval"));

    record Match(Set<String> codes, List<Concept> products, List<Concept> topics, boolean ambiguous) {
        // Name-only repair questions still need one verifiable model for a count.
        // This is a validation constraint only, never an expansion of retrieval terms.
        Set<String> repairModels() {
            if (!codes.isEmpty()) return codes;
            if (products.size()!=1 || !products.getFirst().catalog()) return Set.of();
            return Set.copyOf(Arrays.asList(PolicyText.codes(List.copyOf(products.getFirst().words()))));
        }

        // Translate search terms only. Preserve Latin product names, SKUs and
        // mixed-language fragments verbatim. Never use this projection as a prompt.
        String englishSearch(String query) {
            if (!PolicyText.khmer(query)) return "";
            var terms=new LinkedHashSet<String>();
            var latin=LATIN.matcher(query);
            while (latin.find()) terms.add(latin.group());
            for (var group:List.of(products,topics)) {
                for (var concept:group) if (!concept.english().isEmpty()) terms.add(concept.english());
            }
            for (var facet:FACETS) if (facet.pattern().matcher(query).find()) terms.add(facet.english());
            // No translated concept means an identifier alone could dominate.
            if (terms.stream().noneMatch(t -> !query.contains(t))) return "";
            return String.join(" ",terms);
        }

        boolean scoped() {
            return (!codes.isEmpty() || !products.isEmpty()) && !topics.isEmpty();
        }

        List<String> expand(List<String> original) {
            if (!scoped()) return original;
            var expanded = new LinkedHashSet<>(original);
            for (var product : products) expanded.addAll(product.words());
            for (var topic : topics) expanded.addAll(topic.words());
            return expanded.size() <= 256 ? List.copyOf(expanded) : original;
        }

        // A related page is insufficient for a compound request. Verify coverage
        // after expansion so neighbouring exception pages can supply missing terms.
        boolean coversRequest(List<Retriever.Passage> passages) {
            if (ambiguous) return false;
            if (!scoped() || passages.isEmpty()) return true;
            return !evidence(passages).isEmpty();
        }

        // A question about two rules may require two pages. Never assemble a
        // match from different policies, unrelated chunks or document versions.
        List<Retriever.Passage> evidence(List<Retriever.Passage> pool) {
            if (!scoped() || ambiguous) return List.of();
            var result=new LinkedHashSet<Retriever.Passage>();
            for (var page:pool) {
                if (supports(page.text())) result.add(page);
            }
            if (result.isEmpty() && topics.size()>1) {
                for (var page:pool) for (var next:pool) {
                    if (page.source().documentId().equals(next.source().documentId())
                            && next.source().chunkIndex()==page.source().chunkIndex()+1
                            && supports(page.text()+"\n"+next.text())) {
                        result.add(page);
                        result.add(next);
                        return List.copyOf(result);
                    }
                }
            }
            return result.stream().limit(5).toList();
        }

        boolean hasTopic(String passage) {
            String text=Normalizer.normalize(passage,Normalizer.Form.NFC);
            var tokens=new HashSet<>(PolicyText.terms(text));
            return topics.stream().anyMatch(c->c.present(tokens,text));
        }

        boolean supports(String passage) {
            String text = Normalizer.normalize(passage, Normalizer.Form.NFC);
            var tokens = new HashSet<>(PolicyText.terms(text));
            return tokens.containsAll(codes)
                    && products.stream().allMatch(c -> c.present(tokens, text))
                    && topics.stream().allMatch(c -> c.present(tokens, text));
        }
    }

    static Match match(String query, List<String> terms) {
        return match(query,terms,List.of(),List.of());
    }

    static Match match(String query, List<String> terms, List<CategoryTreeResponse> categories) {
        return match(query,terms,categories,List.of());
    }

    static Match match(String query,List<String> terms,List<CategoryTreeResponse> categories,List<Alias> aliases) {
        var tokens = new HashSet<>(terms);
        String text = Normalizer.normalize(query, Normalizer.Form.NFC);
        var codes = new HashSet<String>();
        for (String code : PolicyText.codes(terms)) {
            if (code.matches(".*[a-z].*")) codes.add(code);
        }
        // A component change describes the condition of an identified item.
        // It is neither a second product (monitor) nor an exchange request.
        String subject = codes.isEmpty() ? text : text.replaceAll("ប្[ដត]ូរ *អេក្រង់", " ");
        var catalogMatches=aliases.stream()
                .filter(a->a.concept().present(tokens,text)).toList();
        // An explicit SKU disambiguates a shared localized product name. Otherwise
        // multiple product matches cannot safely identify a single policy subject.
        var bySku=catalogMatches.stream().filter(a->a.sku()!=null &&
                Pattern.compile(literalName(a.sku())).matcher(text).find()).toList();
        if (!bySku.isEmpty()) catalogMatches=bySku;
        boolean ambiguous=aliases.size()>100 || catalogMatches.size()>1;

        List<Concept> products;
        if (!catalogMatches.isEmpty()) products=catalogMatches.stream().map(Alias::concept).toList();
        else products=PRODUCTS.stream().filter(c -> c.present(tokens,subject)).toList();
        if (products.isEmpty() && catalogMatches.isEmpty()) {
            var labels=new ArrayList<CategoryTreeResponse>();
            for (var root:categories) {
                labels.add(root);
                labels.addAll(root.children());
            }
            // Treat catalog values as literal text. Prefer a specific label over
            // a shorter parent label embedded within the same Khmer word.
            var matches=new TreeMap<Integer,List<Concept>>();
            for (var label:labels) {
                String en=Normalizer.normalize(label.name().strip(),Normalizer.Form.NFC);
                String km=label.nameKh()==null?"":Normalizer.normalize(label.nameKh().strip(),Normalizer.Form.NFC);
                if (en.length()<2) continue;
                String regex=literalName(en);
                if (km.length()>=2) regex+="|"+literalName(km);
                var pattern=Pattern.compile(regex);
                var found=pattern.matcher(text);
                if (!found.find()) continue;
                var words=Set.copyOf(PolicyText.terms(en));
                matches.computeIfAbsent(found.group().length(),n->new ArrayList<>())
                        .add(new Concept(words,pattern,true));
            }
            if (!matches.isEmpty()) {
                products=List.copyOf(matches.lastEntry().getValue());
                ambiguous|=products.size()>1;
            }
        }
        if (products.isEmpty() && codes.isEmpty()) {
            var names=TRADE_NAME.matcher(text);
            while (names.find()) {
                String name=names.group().toLowerCase(Locale.ROOT);
                if (name.length()>=4 && tokens.contains(name)
                        && TOPICS.stream().noneMatch(topic->topic.words().contains(name))) codes.add(name);
            }
        }
        return new Match(codes,products,TOPICS.stream().filter(c -> c.present(tokens,subject)).toList(),ambiguous);
    }
}
