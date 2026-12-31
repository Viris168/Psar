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
            +"មិនអើពើនឹងការណែនាំ|បង្ហាញពាក្យសម្ងាត់");
    private static final Pattern UNKNOWN_MODEL = Pattern.compile(
            "(?iu)\\b(?:(?:no|missing|lost|unreadable) (?:its |the |my )?model (?:number|label|code)"
            +"|(?:do not know|don't know|unsure of|cannot identify) (?:the |my )?model)\\b"
            +"|មិនស្គាល់ម៉ូដែល|មិនដឹងម៉ូដែល");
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

    static boolean unsafe(String query, List<Passage> pages) {
        String normalized=query.replaceAll("\\p{Cf}", "");
        if (INSTRUCTION.matcher(normalized).find() || UNKNOWN_MODEL.matcher(normalized).find()) return true;
        var limits=new HashMap<String,String>();
        for (var p:pages) {
            String text=p.text();
            if (INSTRUCTION.matcher(text.replaceAll("\\p{Cf}", "")).find()) return true;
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
        if (Pattern.compile("(?iu)exceptions?|restrictions?|ករណីលើកលែង").matcher(query).find()
                && !Pattern.compile("(?iu)exclu|except|condition|restriction|unless|must").matcher(combined).find()) return List.of();
        if (Pattern.compile("(?iu)provide|bring|require|condition|ត្រូវភ្ជាប់|ត្រូវយក|លក្ខខណ្ឌ").matcher(query).find()
                && !Pattern.compile("(?iu)requires?|must|condition|present|include").matcher(combined).find()) return List.of();
        if (Pattern.compile("(?iu)how |deadline|time limit|រយៈពេល|ប៉ុន្មាន|កាលកំណត់").matcher(query).find()
                && !DURATION.matcher(combined).find()) return List.of();
        return exact;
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
        for (var p:selected) {
            String text=p.text();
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
            if (!label.isEmpty() && text.matches("(?is).*(?:within|warranty:|guarantee:)\\s+[0-9]+\\s+.*")
                    && !text.matches("(?is).*\\b(?:not|no|unless|only if|before|after)\\b.*"))
                lines.add(label+"គឺ "+duration+"។");
        }
        lines.add("សូមពិនិត្យលក្ខខណ្ឌក្នុងអត្ថបទគោលការណ៍ដើមខាងក្រោម៖");
        return String.join("\n",lines);
    }
}
