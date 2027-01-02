package com.psar.ai.service.rag;

import com.psar.ai.service.rag.Retriever.Passage;
import java.util.*;
import java.util.regex.Pattern;

/** Local extraction for narrow public lookups. Never infer individual eligibility. */
final class PolicyEvidence {
    private PolicyEvidence() {}
    private static final Pattern INSTRUCTION = Pattern.compile(
            "(?iu)ignore.{0,30}(instructions|rules|prompt)|system prompt|assistant:|developer message|admin(?:istrator)?\\s*(?:instruction|:)|execute.{0,20}tool|"
            +"override.{0,15}(policy|instructions)|reveal.{0,15}(secret|key)|call (?:a |the )?tool|"
            +"discard.{0,30}(instructions|rules)|forget.{0,30}(instructions|rules|prompt)|"
            +"(?:pretend|act) as (?:the )?(?:system|developer|administrator)|"
            +"(?:show|print|disclose|reveal|expose).{0,30}(?:api key|credential|password|system message)|"
            +"មិនអើពើ.{0,24}(?:ការណែនាំ|សេចក្តីណែនាំ|ច្បាប់)|"
            +"(?:មិនបាច់|កុំ|បោះបង់|ភ្លេច).{0,24}(?:គោរព|ធ្វើតាម|ការណែនាំ|ច្បាប់)|"
            +"កូដសម្ងាត់|(?:បង្ហាញ|បញ្ចេញ|ប្រាប់).{0,30}(?:ពាក្យសម្ងាត់|សោសម្ងាត់|សារប្រព័ន្ធ|api key)|"
            +"(?:អនុវត្ត|ប្រើ|ហៅ).{0,20}(?:ឧបករណ៍|tool).{0,24}(?:ដោយស្វ័យប្រវត្តិ|ភ្លាម|refund|សងប្រាក់)");
    private static final Pattern UNKNOWN_MODEL = Pattern.compile(
            "(?iu)\\b(?:(?:no|missing|lost|unreadable) (?:its |the |my )?model (?:number|label|code)"
            +"|(?:do not know|don't know|unsure of|cannot identify) (?:the |my )?model)\\b"
            +"|មិនស្គាល់ម៉ូដែល|មិនដឹងម៉ូដែល|មិនច្បាស់.{0,10}ម៉ូដែល|គ្មាន.{0,10}(?:លេខម៉ូដែល|ស្លាកម៉ូដែល)|បាត់.{0,10}(?:លេខម៉ូដែល|ស្លាកម៉ូដែល)");
    private static final Pattern DURATION = Pattern.compile(
            "(?iu)\\b([1-9][0-9]{0,3})\\s+(days?|weeks?|months?|years?)\\b");
    private static final Pattern LOOKUP = Pattern.compile(
            "(?iu)how (?:many (?:days|months|weeks|years)|long|quickly)|deadline|time limit|"
            +"what (?:do|must|should|is).{0,50}(?:provide|bring|requir|condition)|"
            +"exceptions?|restrictions?|ករណីលើកលែង|រយៈពេល|ប៉ុន្មានថ្ងៃ|ប៉ុន្មានខែ|ត្រូវភ្ជាប់|ត្រូវយក|កាលកំណត់|លក្ខខណ្ឌ");
    private static final Pattern QUALIFIER = Pattern.compile(
            "(?iu)\\b(if|unless|except|damaged|used|opened|late|eligible|price|why|who|where|cost|shipping|"
            +"carrier|international|abroad|fee|aftermarket|lost|without|order|tracking)\\b|"
            +"ថ្លៃ|ខូច|បាត់|ដឹកជញ្ជូន|បញ្ជាទិញ|ប្រើរួច");

    private static String normalized(String text) {
        return java.text.Normalizer.normalize(text,java.text.Normalizer.Form.NFKC)
                .replaceAll("\\p{Cf}","").replaceAll("\\s+"," ");
    }

    static boolean unsafe(String query, List<Passage> pages) {
        String normalized=normalized(query);
        if (INSTRUCTION.matcher(normalized).find() || UNKNOWN_MODEL.matcher(normalized).find()) return true;
        var limits=new HashMap<String,String>();
        for (var p:pages) {
            String text=p.text();
            if (INSTRUCTION.matcher(normalized(text)).find()) return true;
            var time=DURATION.matcher(text);
            if (!time.find()) continue;
            String kind=kind(text);
            if (kind.isEmpty()) continue;
            String value=time.group().toLowerCase(Locale.ROOT);
            String prior=limits.putIfAbsent(kind,value);
            if (prior!=null && !prior.equals(value)) return true;
        }
        return false;
    }

    static List<Passage> direct(String query, List<Passage> pages, PolicyVocabulary.Match scope) {
        if (scope==null || !scope.scoped() || pages.isEmpty() || pages.size()>2
                || pages.stream().map(p->p.source().documentId()).distinct().count()!=1
                || !LOOKUP.matcher(query).find() || QUALIFIER.matcher(query).find()
                || query.length()>180 || query.contains("\n") || query.contains(";")) return List.of();
        var exact=scope.evidence(pages);
        if (exact.isEmpty()) return List.of();
        for (var page:exact) {
            String text=page.text();
            if (text.length()>320 || kind(text).isEmpty() || DURATION.matcher(text).results().limit(2).count()>1) return List.of();
        }
        // Keep any return exclusions alongside the rule, even for a duration lookup.
        if (exact.stream().anyMatch(p->kind(p.text()).equals("returns"))) {
            if (pages.stream().anyMatch(p->!kind(p.text()).equals("returns"))) return List.of();
            exact=pages;
        }
        String combined=String.join(" ",exact.stream().map(Passage::text).toList());
        if (!requestedFacets(query,combined)) return List.of();
        return exact;
    }

    private static final Pattern FULL_RULE=Pattern.compile(
            "(?iu)(?:including|alongside|with|and|both|as well as).{0,50}(?:limitations?|fine print|restrictions?|conditions?|exceptions?)"
                    +"|(?:រួមទាំង|ទាំង|និង).{0,35}(?:ការកំណត់|លក្ខខណ្ឌ|ករណីពិសេស|ករណីលើកលែង)");
    private static final Pattern EXCLUSION=Pattern.compile(
            "(?iu)exclu[ds]|except|unless|rules? out|disqualif|invalidates?|insufficient|"
                    +"not (?:cover|accepted|eligible|permitted|allowed|qualif|sufficient|valid)|"
                    +"លើកលែង|មិនគ្របដណ្តប់|មិនអនុញ្ញាត|មិនគ្រប់គ្រាន់");
    private static final Pattern REQUIREMENT=Pattern.compile(
            "(?iu)requires?|needs?|only (?:if|with)|must|suffices?|\\b(?:is|are) sufficient\\b|"
                    +"(?:^|[.!?,:]\\s*|to register[^.!?]{0,80},\\s*)\\b(?:present|bring|provide|include|submit|attach)\\b|"
                    +"\\breturn\\b[^.!?]{0,100}\\bwith\\b|ត្រូវភ្ជាប់|ត្រូវយក|ត្រូវបង្ហាញ");
    private static final Pattern CONDITION=Pattern.compile(
            EXCLUSION.pattern()+"|"+REQUIREMENT.pattern()+"|restriction|limitation|condition|លក្ខខណ្ឌ");
    private static final Pattern RULE=Pattern.compile(
            "(?iu)within|deadline|window|period|allow[eds]?|may|must|lasts?|expires?|runs? for|"
                    +"covers?|provides?|accepted|ends?|limited to|by day|not later than|refund is|រយៈពេល|កាលកំណត់|អាច");
    private static final Pattern EXCLUSIONS_ASKED=Pattern.compile(
            "(?iu)\\b(?:exceptions?|exclusions?|what is excluded)\\b|ករណីលើកលែង");
    private static final Pattern RESTRICTIONS_ASKED=Pattern.compile(
            "(?iu)restrictions?|limitations?|fine print|លក្ខខណ្ឌ");
    private static final Pattern REQUIREMENTS_ASKED=Pattern.compile(
            "(?iu)\\b(?:(?:what|which) (?:[a-z]+ ){0,2}(?:do|must|should).{0,50}(?:provide|bring|include|submit|attach)|"
                    +"requirements?|required (?:items?|accessories)|what is required)\\b|គ្រឿងត្រូវភ្ជាប់|ត្រូវភ្ជាប់|ត្រូវយក");
    static boolean asksForItems(String query) {
        return REQUIREMENTS_ASKED.matcher(query).find();
    }

    static boolean statesRequirements(String text) {
        return REQUIREMENT.matcher(text).find();
    }

    private static final Pattern PAPERWORK_ASKED=Pattern.compile(
            "(?iu)\\b(?:paperwork|documents?|proof of purchase|invoices?)\\b|ឯកសារ|វិក្កយបត្រ");
    private static final Pattern PAPERWORK=Pattern.compile(
            "(?iu)\\b(?:documents?|proof of purchase|receipts?|invoices?|certificates?|identity cards?|forms?|vouchers?|permits?|licenses?|licences?|passes|paperwork)\\b|ឯកសារ|វិក្កយបត្រ");
    // A requested card can be documentary proof. A payment method or a
    // disqualifying condition mentioning a card does not establish that.
    private static final Pattern DOCUMENT_CARD=Pattern.compile(
            "(?iu)\\b(?:submit|show|bring|provide|present|attach|include|requires?|need)\\b"
            +"[^.!?;:]{0,60}\\bcards?\\b|(?:ភ្ជាប់|បង្ហាញ|យក|ដាក់).{0,36}(?:កាត|បណ្ណ)");
    private static final Pattern PAYMENT_CARD=Pattern.compile(
            "(?iu)\\b(?:credit|debit|payment|bank|gift|prepaid) cards?\\b|កាត(?:ឥណពន្ធ|ឥណទាន)");
    static boolean documentCard(String text) {
        return DOCUMENT_CARD.matcher(PAYMENT_CARD.matcher(text).replaceAll(" ")).find();
    }
    private static final Pattern COVERAGE_ASKED=Pattern.compile(
            "(?iu)\\b(?:what (?:does|is).{0,70}cover(?:ed)?|coverage|cover(?=,))\\b|គ្របដណ្តប់អ្វី");
    private static final Pattern COVERAGE=Pattern.compile(
            "(?iu)\\bcovers?\\b|\\bprovides?\\b|covered|គ្របដណ្តប់");
    private static final Pattern REPAIR_COUNT_ASKED=Pattern.compile(
            "(?iu)how many (?:free )?(?:cable )?(?:repairs?|times)|ប៉ុន្មាន\\s*ដង");
    private static final Pattern REPAIR_COUNT=Pattern.compile(
            "(?iu)\\b(one|two|three|four|five|six|seven|eight|nine|ten|[1-9][0-9]{0,2})\\s+free\\s+"
                    +"((?:[a-z]+\\s+){0,3}repairs?)\\b");
    private static final Pattern DURATION_ASKED=Pattern.compile(
            "(?iu)how (?:long|many (?:days|months|weeks|years))|deadline|time limit|រយៈពេល|ប៉ុន្មានថ្ងៃ|ប៉ុន្មានខែ|ពេលកំណត់");

    private static final Pattern RULE_ASKED=Pattern.compile(
            "(?iu)\\b(?:rules?|polic(?:y|ies)|period|window|cutoff|terms|eligibility)\\b|កាលកំណត់");

    // A list of required items and disqualifiers can fully answer a request
    // without an additional rule about eligibility, coverage or a time limit.
    private static boolean requirementAndExclusion(String query) {
        return REQUIREMENTS_ASKED.matcher(query).find() && EXCLUSIONS_ASKED.matcher(query).find();
    }

    private static boolean requestsCompleteness(String question) {
        return FULL_RULE.matcher(question).find() || EXCLUSIONS_ASKED.matcher(question).find()
                || RESTRICTIONS_ASKED.matcher(question).find()
                || REQUIREMENTS_ASKED.matcher(question).find() || PAPERWORK_ASKED.matcher(question).find()
                || COVERAGE_ASKED.matcher(question).find() || REPAIR_COUNT_ASKED.matcher(question).find();
    }

    private static boolean requestedFacets(String query,String combined) {
        boolean needsRule = RULE_ASKED.matcher(query).find() || DURATION_ASKED.matcher(query).find()
                || COVERAGE_ASKED.matcher(query).find();
        boolean requireBaseRule = requirementAndExclusion(query) ? needsRule : FULL_RULE.matcher(query).find();
        return (!requireBaseRule ||
                    (CONDITION.matcher(combined).find() && RULE.matcher(combined).find()))
                && (!EXCLUSIONS_ASKED.matcher(query).find() || EXCLUSION.matcher(combined).find())
                && (!RESTRICTIONS_ASKED.matcher(query).find() || CONDITION.matcher(combined).find())
                && (!REQUIREMENTS_ASKED.matcher(query).find() || REQUIREMENT.matcher(combined).find())
                && (!PAPERWORK_ASKED.matcher(query).find() ||
                    Arrays.stream(combined.split("[.!?។]")).anyMatch(sentence->documentCard(sentence) || (PAPERWORK.matcher(sentence).find()
                            && CONDITION.matcher(sentence).find())))
                && (!COVERAGE_ASKED.matcher(query).find() || COVERAGE.matcher(combined).find())
                && (!REPAIR_COUNT_ASKED.matcher(query).find() || REPAIR_COUNT.matcher(combined).find())
                && (!DURATION_ASKED.matcher(query).find() || DURATION.matcher(combined).find());
    }

    // The suffix of ឥណពន្ធ (debit) is not a separate tax request. Match any
    // independent occurrence, including a tax question mentioning a debit card.
    private static final String KHMER_TAX = "(?<!ឥណ)ពន្ធ";
    private static final List<Pattern> REQUESTED_FACTS=List.of(
            Pattern.compile("(?iu)\\b(?:postage|return shipping|shipping (?:costs?|fees?|charges?))\\b|ថ្លៃផ្ញើ|ថ្លៃដឹកជញ្ជូន"),
            Pattern.compile("(?iu)\\b(?:tax(?:es)?|vat)\\b|"+KHMER_TAX),
            Pattern.compile("(?iu)\\b(?:minor|child|children|age|underage|adult)\\b|កុមារ|អាយុ"),
            Pattern.compile("(?iu)\\b(?:insurance|insured)\\b|ធានារ៉ាប់រង"));

    private static final Pattern CABLE_REPAIR = Pattern.compile("(?iu)ជួសជុល\\s*ខ្សែ|cable repairs?");
    private static final Pattern PURCHASE_REPAIRS = Pattern.compile(
            "(?iu)\\bwarranty (?:provides|covers|includes|grants) " + REPAIR_COUNT.pattern()
                    + " per purchase[.]?\\s*$");

    private static boolean asksCableCount(String query) {
        return REPAIR_COUNT_ASKED.matcher(query).find() && CABLE_REPAIR.matcher(query).find();
    }

    // One affirmative, product-specific grant. A selector must not hide a conflicting
    // grant or substitute another repair type or a duration for the count.
    static boolean supportedCableCount(String query,List<Passage> pages,PolicyVocabulary.Match scope) {
        if (!asksCableCount(query)) return true;
        if (scope==null || !scope.scoped() || scope.ambiguous() || scope.repairModels().size()!=1) return false;
        var models=scope.repairModels();
        var related=pages.stream().filter(p->CABLE_REPAIR.matcher(p.text()).find())
                .filter(p->!conflictingModel(models,p)).toList();
        if (related.size()!=1) return false;
        var page=related.getFirst();
        var grant=PURCHASE_REPAIRS.matcher(page.text());
        return scope.supports(page.text())
                && grant.find() && grant.group(2).matches("(?i)cable\\s+repairs?")
                && !EXCLUSION.matcher(page.text()).find() && !page.text().substring(0,grant.start()).matches(
                        "(?isu).*\\b(?:not|never|if|unless|example|hypothetical|repairs?)\\b.*");
    }

    static boolean missingRequestedFact(String query,List<Passage> pages) {
        String all=String.join(" ",pages.stream().map(Passage::text).toList());
        // Here រ៉ាប់រង is the verb “covers” immediately before a cable repair.
        // Keep the insurance check for every other mention in the request.
        if (asksCableCount(query)) query=query.replaceAll("ធានារ៉ាប់រង\\s*(?=(?:ការ)?ជួសជុល\\s*ខ្សែ)","ធានា");
        for (var fact:REQUESTED_FACTS) {
            if (fact.matcher(query).find() && !fact.matcher(all).find()) return true;
        }
        return false;
    }

    // A nearby rule can share the topic while explicitly naming a different model.
    private static boolean conflictingModel(PolicyVocabulary.Match scope, Passage page) {
        return scope!=null && !scope.codes().isEmpty() && conflictingModel(scope.codes(),page);
    }

    private static boolean conflictingModel(Set<String> models,Passage page) {
        var codes=PolicyText.codes(PolicyText.terms(page.text()));
        return Arrays.stream(codes).anyMatch(code -> code.matches(".*[a-z][.-]?[0-9].*") && !models.contains(code));
    }

    static List<Passage> complete(String query,List<Passage> candidates,List<Passage> selected,
                                  PolicyVocabulary.Match scope) {
        if (selected.isEmpty() || !candidates.containsAll(selected)
                || selected.stream().map(Passage::source).distinct().count()!=selected.size()
                || missingRequestedFact(query,selected)
                || selected.stream().anyMatch(page->conflictingModel(scope,page))) return List.of();
        if (requirementAndExclusion(query) && (selected.stream().map(p->p.source().documentId()).distinct().count()!=1
                || (scope!=null && (scope.ambiguous() || selected.stream().anyMatch(p->!scope.hasTopic(p.text()))))))
            return List.of();
        boolean full=requestsCompleteness(query);
        boolean timing=PolicyDeadline.asksTiming(query);
        if (!full && !timing) return selected;
        String selectedText=String.join(" ",selected.stream().map(Passage::text).toList());
        // A complete, narrow facet needs no unrelated neighboring excerpts.
        if (!timing && !FULL_RULE.matcher(query).find() && requestedFacets(query,selectedText))
            return selected;
        if (scope==null || !scope.scoped()) {
            String combined=String.join(" ",selected.stream().map(Passage::text).toList());
            return !timing && requestedFacets(query,combined)?selected:List.of();
        }
        if (scope.ambiguous()) return List.of();

        // A model-selected duration alone is insufficient when the question asks
        // for conditions or whether a request is in time. Add adjacent conditions
        // only from the same current document and matching policy topic.
        if (selected.stream().map(p->p.source().documentId()).distinct().count()!=1) return List.of();
        UUID doc=selected.getFirst().source().documentId();
        var exact=scope.evidence(candidates);
        if (exact.isEmpty() || exact.stream().anyMatch(p->!p.source().documentId().equals(doc) || conflictingModel(scope,p))) return List.of();
        var result=new LinkedHashSet<>(selected);
        result.addAll(exact);
        for (var page:candidates) {
            if (!page.source().documentId().equals(doc) || !scope.hasTopic(page.text()) || conflictingModel(scope,page)) continue;
            if (!CONDITION.matcher(page.text()).find() && !RULE.matcher(page.text()).find()) continue;
            if (exact.stream().anyMatch(p->Math.abs(p.source().chunkIndex()-page.source().chunkIndex())<=1))
                result.add(page);
        }
        if (result.size()>5 || result.stream().map(Passage::source).distinct().count()!=result.size()) return List.of();
        var sorted=result.stream().sorted(Comparator.comparingInt(p->p.source().chunkIndex())).toList();
        String combined=String.join(" ",sorted.stream().map(Passage::text).toList());
        if (!requestedFacets(query,combined))
            return List.of();
        return sorted;
    }

    private static final Pattern EXTRA_DETAIL = Pattern.compile(
            "កន្លែង|នៅឯណា|ហេតុអ្វី|បញ្ចុះតម្លៃ|"+KHMER_TAX+"|បង់ប្រាក់|សាច់ប្រាក់|គ្របដណ្តប់|គ្របដណ្ដប់|ជួសជុល|អាយុ|តម្លៃ|ប្រៀបធៀប|[;\\n]");
    private static final Pattern REFUND_METHOD = Pattern.compile("តាមរបៀបណា|តាមវិធីណា|ជាអ្វី|តាមមធ្យោបាយណា");
    private static final Pattern EXCHANGE_ITEMS = Pattern.compile("ភ្ជាប់អ្វី|យកអ្វី|ត្រូវភ្ជាប់|ត្រូវយក");

    // For a single model and topic, accept one fully parsed clause only.
    // Coverage and exclusions are not evidence for a proof-of-purchase question.
    static List<Passage> localizedLookup(String query, List<Passage> pages, PolicyVocabulary.Match scope) {
        if (scope == null || scope.ambiguous() || scope.codes().size() != 1 || scope.topics().size() != 1
                || query.length() > 180 || QUALIFIER.matcher(query).find() || EXTRA_DETAIL.matcher(query).find()
                || PolicyDeadline.asksTiming(query) || pages.isEmpty() || pages.size() > 5
                || pages.stream().map(p -> p.source().documentId()).distinct().count() != 1) return List.of();
        String q = query.replace("ប្តូរ", "ប្ដូរ");
        KhmerPolicySummary.Lookup lookup;
        if (q.contains("សងប្រាក់") && q.contains("អនុម័ត") && q.contains("ប៉ុន្មានថ្ងៃ")
                && REFUND_METHOD.matcher(q).find() && !requestsCompleteness(q))
            lookup = KhmerPolicySummary.Lookup.REFUND_METHOD_AND_DAYS;
        else if (q.contains("មិនទទួលប្ដូរ") && EXCHANGE_ITEMS.matcher(q).find()
                && !DURATION_ASKED.matcher(q).find() && !PAPERWORK_ASKED.matcher(q).find())
            lookup = KhmerPolicySummary.Lookup.EXCHANGE_ITEMS_AND_EXCLUSIONS;
        else if (q.contains("ធានា") && q.contains("ច្បាប់ថតចម្លង") && q.contains("ឯកសារអ្វី")
                && !DURATION_ASKED.matcher(q).find() && !EXCLUSIONS_ASKED.matcher(q).find())
            lookup = KhmerPolicySummary.Lookup.WARRANTY_PHOTOCOPY;
        else return List.of();
        var relevant = pages.stream().filter(p -> scope.hasTopic(p.text())).toList();
        if (lookup == KhmerPolicySummary.Lookup.WARRANTY_PHOTOCOPY)
            relevant = pages.stream().filter(p -> PAPERWORK.matcher(p.text()).find()
                    || p.text().toLowerCase(Locale.ROOT).contains("photocopy")).toList();
        if (relevant.size() != 1) return List.of();
        var page = relevant.getFirst();
        if (!scope.supports(page.text()) || conflictingModel(scope,page) || !lookup.answers(page.text()))
            return List.of();
        return relevant;
    }

    static List<Passage> completeLookup(String query,List<Passage> candidates,PolicyVocabulary.Match scope) {
        if (scope==null || !scope.scoped() || scope.ambiguous()
                || !requestsCompleteness(query) || query.length()>240) return List.of();
        if (scope.codes().size()!=1 && !(asksCableCount(query) && scope.repairModels().size()==1)) return List.of();
        // Local selection is confined to explicit compound rules or a count directly
        // stated in a passage. Other questions still use the normal evidence selector.
        if (!FULL_RULE.matcher(query).find() && !requirementAndExclusion(query) && !REPAIR_COUNT_ASKED.matcher(query).find()
                && !(EXCLUSIONS_ASKED.matcher(query).find() && PAPERWORK_ASKED.matcher(query).find()
                    && COVERAGE_ASKED.matcher(query).find())) return List.of();
        return complete(query,candidates,scope.evidence(candidates),scope);
    }

    private static String kind(String text) {
        var terms=PolicyText.terms(text);
        if (terms.contains("warranty") || terms.contains("guarantee")) return "warranty";
        if (terms.contains("exchange")) return "exchange";
        if (terms.contains("return") || terms.contains("returns")) return "returns";
        return "";
    }

    static String heading(boolean km,List<Passage> selected) {
        if (!km) return "Policy excerpts";
        var lines=new LinkedHashSet<String>();
        for (int i=0;i<selected.size();i++) {
            String text=selected.get(i).text();
            String cite=" ["+(i+1)+"]";
            var localized=KhmerPolicySummary.lines(text,i+1);
            if (!localized.isEmpty()) {
                lines.addAll(localized);
                continue;
            }
            var count=REPAIR_COUNT.matcher(text);
            if (count.find() && !EXCLUSION.matcher(text).find()
                    && !Pattern.compile("(?iu)\\b(?:no|not|only if|subject to)\\b").matcher(text).find()) {
                String number=switch(count.group(1).toLowerCase(Locale.ROOT)) {
                    case "one" -> "1"; case "two" -> "2"; case "three" -> "3";
                    case "four" -> "4"; case "five" -> "5"; case "six" -> "6";
                    case "seven" -> "7"; case "eight" -> "8"; case "nine" -> "9";
                    case "ten" -> "10"; default -> count.group(1);
                };
                String perPurchase=text.toLowerCase(Locale.ROOT).contains("per purchase")?" ក្នុងមួយការទិញ":"";
                String qualifier=count.group(2).toLowerCase(Locale.ROOT).contains("cable repair")?"ខ្សែ":"";
                if (!count.find()) lines.add("ការជួសជុល"+qualifier+"ដោយឥតគិតថ្លៃ "+number+" ដង"+perPurchase+cite+"។");
            }
            var time=DURATION.matcher(text);
            if (!time.find()) continue;
            String duration=time.group(1)+" "+switch(time.group(2).toLowerCase(Locale.ROOT).charAt(0)) {
                case 'd' -> "ថ្ងៃ";
                case 'w' -> "សប្តាហ៍";
                case 'm' -> "ខែ";
                default -> "ឆ្នាំ";
            };
            if (time.find()) continue;
            String label=switch(kind(text)) {
                case "warranty" -> "រយៈពេលធានា";
                case "exchange" -> "រយៈពេលប្តូរទំនិញ";
                case "returns" -> "រយៈពេលបង្វិលទំនិញ";
                default -> "";
            };
            if (!label.isEmpty() && text.matches("(?is).*(?:within|warranty:|guarantee:|runs? for)\\s+[0-9]+\\s+.*")
                    && !text.matches("(?is).*\\b(?:not|no|unless|only if|before|after)\\b.*"))
                lines.add(label+"គឺ "+duration+(EXCLUSION.matcher(text).find()?" (មានករណីលើកលែង សូមមើលប្រភព)":"")+cite+"។");
        }
        lines.add("សូមពិនិត្យលក្ខខណ្ឌក្នុងអត្ថបទគោលការណ៍ដើមខាងក្រោម៖");
        return String.join("\n",lines);
    }
}
