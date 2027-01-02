package com.psar.ai.service.rag;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Translate only complete, recognized clauses. A missing noun, unknown modifier
 * or extra condition leaves the original excerpt for the reader. All output is
 * built from fixed phrases and bounded quantities, never free-form source text.
 */
final class KhmerPolicySummary {
    private KhmerPolicySummary() {}

    // A short product label ending in an alphanumeric code, not an arbitrary
    // sentence prefix such as "unless" or "not". Preserve case for label words.
    private static final Pattern QUALIFIER = Pattern.compile(
            "(?i)\\b(?:if|unless|without|not|no|never|only|may|might|hypothetical|example|previously|formerly|obsolete|expired|draft)\\b");
    private static final String PRODUCT = "(?:The )?(?:[A-Z][a-zA-Z0-9-]{1,30} ){0,4}[A-Z]{1,8}[0-9]{1,8}";
    private static final String DAYS = "([1-9][0-9]{0,2}) days? (?:from|of) receipt";
    private static final Pattern RETURN_LIMIT = Pattern.compile(PRODUCT +
            " (?:returns are (?:allowed|accepted)|return requests (?:must be submitted|are due)) within " + DAYS +
            "(?:, except (?:units|products|items) with a replaced (battery|screen|keyboard))?\\.?");
    private static final Pattern WARRANTY_LIMIT = Pattern.compile(PRODUCT +
            " warranty(?: coverage)? (?:lasts|runs for) ([1-9][0-9]{0,2}) (months?|years?) from purchase\\.?");
    private static final Pattern REFUND = Pattern.compile(PRODUCT +
            " refunds are (issued as store credit|sent to the original debit card|sent to the original payment card)" +
            " within ([a-z]+|[1-9][0-9]{0,2}) business days? (?:of|after) approval\\.?");
    private static final Pattern SERVICE = Pattern.compile(PRODUCT +
            " warranty repairs are handled at the (north|south|east|west) (?:service )?desk on ([A-Z][a-z]+)s\\.?");
    private static final Pattern ITEMS = Pattern.compile(PRODUCT + " exchanges require ([a-z ]{1,70})\\.?");
    private static final Pattern COVERAGE = Pattern.compile(PRODUCT +
            " warranty (covers|excludes) ([a-z ]{1,70})\\.?");
    private static final Pattern CONDITIONS = Pattern.compile(
            "(?:For (?:a |an )?" + PRODUCT + " (returns?|exchanges?), |" +
            PRODUCT + " (returns?|exchanges?)(?: requirements)?:? (?:[•*-] )?)(.+)");
    private static final Pattern REQUIRED = Pattern.compile(
            "(?i)(?:required items?: |bring |include |present |submit |attach )(?:the |a |an )?([a-z ]{1,70})\\.?");
    private static final Pattern EXCLUDED = Pattern.compile(
            "(?i)(?:a |an )?([a-z ]{1,45}) (?:disqualifies|rules out|invalidate|invalidates) (?:a |an |the )?(return|exchange)\\.?");
    private static final Pattern EXCLUDED_PRODUCT = Pattern.compile(
            "(?:A |An )?([a-zA-Z ]{1,45}) (?:disqualifies|rules out|invalidate|invalidates) (?:a |an |the )?" +
            PRODUCT + " (return|exchange)\\.?");
    private static final Pattern SEPARATOR = Pattern.compile("\\. | [•*-] ");
    private static final Pattern PROOF = Pattern.compile("(?:(?:To (?:file|register) (?:a |an )?" + PRODUCT +
            " warranty claim|For " + PRODUCT + " warranty claims), |" + PRODUCT +
            " warranty claims?: )present the original (sales invoice|digital invoice|invoice)\\." +
            "(?: A (card slip|bank transfer screenshot|photocopy)(?: alone)? is insufficient\\.)?");

    private static final Map<String,String> COUNT = Map.of("one","1","two","2","three","3","four","4",
            "five","5","six","6","seven","7","eight","8","nine","9","ten","10");
    private static final Map<String,String> WEEKDAY = Map.of("Monday","ចន្ទ","Tuesday","អង្គារ","Wednesday","ពុធ",
            "Thursday","ព្រហស្បតិ៍","Friday","សុក្រ","Saturday","សៅរ៍","Sunday","អាទិត្យ");
    private static final Map<String,String> DIRECTION = Map.of("north","ជើង","south","ត្បូង","east","កើត","west","លិច");
    private static final Map<String,String> PARTS = Map.ofEntries(
            Map.entry("travel sleeve","ស្រោមសម្រាប់ធ្វើដំណើរ"), Map.entry("calibration card","កាតក្រិតតម្រូវ"),
            Map.entry("lens cap","គម្របកែវថត"), Map.entry("cloth","ក្រណាត់"), Map.entry("dock","ជើងភ្ជាប់ឧបករណ៍"),
            Map.entry("switch","កុងតាក់"), Map.entry("base","ជើងទម្រ"), Map.entry("shades","គម្របអំពូល"),
            Map.entry("modified plugs","ឌុយភ្លើងដែលបានកែប្រែ"), Map.entry("bulbs","អំពូល"),
            Map.entry("original filter","តម្រងដើម"), Map.entry("tank","ធុងទឹក"),
            Map.entry("original tank","ធុងទឹកដើម"), Map.entry("filter","តម្រង"),
            Map.entry("charger","ឆ្នាំងសាក"), Map.entry("battery","ថ្ម"), Map.entry("cables","ខ្សែ"),
            Map.entry("power adapter","អាដាប់ទ័រផ្គត់ផ្គង់ថាមពល"), Map.entry("usb receiver","ឧបករណ៍ទទួលសញ្ញា USB"),
            Map.entry("printed receipt","បង្កាន់ដៃបោះពុម្ព"), Map.entry("display faults","បញ្ហាអេក្រង់"),
            Map.entry("cracked screens","អេក្រង់ប្រេះ"), Map.entry("speaker faults","បញ្ហាឧបករណ៍បំពងសំឡេង"));
    private static final Map<String,String> DISQUALIFIERS = Map.of(
            "torn zip","ខ្សែរ៉ូតរហែក", "wet sensor","ឧបករណ៍ចាប់សញ្ញាសើម",
            "scratched glass","កញ្ចក់ឆ្កូត", "missing serial label","បាត់ស្លាកលេខស៊េរី",
            "painted casing","ស្រោមដែលបានលាបពណ៌", "painted keycaps","គ្រាប់ចុចដែលបានលាបពណ៌",
            "etched lid","គម្របដែលបានឆ្លាក់", "cracked screen","អេក្រង់ប្រេះ");
    private static final Map<String,String> INVOICES = Map.of("sales invoice","វិក្កយបត្រលក់ច្បាប់ដើម",
            "digital invoice","វិក្កយបត្រឌីជីថលច្បាប់ដើម", "invoice","វិក្កយបត្រច្បាប់ដើម");

    // Reuse the bilingual terminology for both questions and evidence. A card
    // requirement cannot by itself answer a question about physical damage.
    private static final List<Pattern> SUBJECTS = java.util.stream.Stream
            .concat(PARTS.entrySet().stream(),DISQUALIFIERS.entrySet().stream())
            .map(e -> Pattern.compile("(?iu)\\b"+Pattern.quote(e.getKey().replaceFirst("(?<!s)s$", ""))+"s?\\b|"+Pattern.quote(e.getValue())+"(?![\\p{M}])"))
            .toList();

    static List<Pattern> subjects(String question) {
        // Khmer compounds can contain a different part name (e.g. cable in zipper).
        // Keep the longest term at each occurrence, including repeated items.
        record Hit(Pattern term, int start, int end) {}
        var hits = SUBJECTS.stream().flatMap(p -> p.matcher(question).results()
                .map(m -> new Hit(p,m.start(),m.end()))).toList();
        return hits.stream().filter(h -> hits.stream().noneMatch(other ->
                other.start() <= h.start() && other.end() >= h.end()
                && other.end()-other.start() > h.end()-h.start()))
                .map(Hit::term).distinct().toList();
    }

    private static String parts(String source) {
        String[] words = source.toLowerCase(Locale.ROOT).split(" and ", -1);
        if (words.length > 2) return null;
        String first = PARTS.get(words[0].replaceFirst("^the ", ""));
        if (words.length == 1 || first == null) return first;
        String second = PARTS.get(words[1].replaceFirst("^the ", ""));
        return second == null ? null : first + " និង" + second;
    }

    private static String exclusion(String noun, String action) {
        String reason = DISQUALIFIERS.get(noun.toLowerCase(Locale.ROOT));
        if (reason == null) return null;
        return "ទំនិញដែល" + (reason.startsWith("បាត់") ? "" : "មាន") + reason + "មិនអាច" + action + "វិញបានទេ";
    }

    // Require every clause on the page to be recognized before summarizing it.
    // A second condition cannot silently switch from an exchange to a return.
    private static List<String> conditions(String source, String cite) {
        var standalone = EXCLUDED_PRODUCT.matcher(source);
        if (standalone.matches()) {
            String line = exclusion(standalone.group(1), standalone.group(2).equals("exchange") ? "ប្ដូរ" : "បង្វិល");
            return line == null ? List.of() : List.of(line + cite);
        }
        var header = CONDITIONS.matcher(source);
        if (!header.matches()) return List.of();
        String topic = (header.group(1) == null ? header.group(2) : header.group(1)).replaceFirst("(?<!s)s$", "");
        String action = topic.equals("exchange") ? "ប្ដូរ" : "បង្វិល";
        String required = null, excluded = null;
        String[] clauses = SEPARATOR.split(header.group(3), -1);
        if (clauses.length > 2) return List.of();
        for (String clause : clauses) {
            var item = REQUIRED.matcher(clause);
            if (item.matches() && required == null) {
                required = parts(item.group(1));
                if (required == null) return List.of();
                continue;
            }
            if (excluded != null) return List.of();
            String body = clause.replaceFirst("(?i)^(?:exceptions?|exclusions?): ", "");
            var denial = EXCLUDED.matcher(body);
            if (denial.matches() && topic.equalsIgnoreCase(denial.group(2))) {
                excluded = exclusion(denial.group(1), action);
            } else if (!body.equals(clause)) {
                excluded = exclusion(body.replaceFirst("\\.$", ""), action);
            }
            if (excluded == null) return List.of();
        }
        String line = required == null ? "" : "ដើម្បី" + action + "ទំនិញ ត្រូវភ្ជាប់" + required + "មកជាមួយ";
        if (excluded != null) line += (required == null ? "" : "។ ") + excluded;
        return List.of(line + cite);
    }

    // Reuse the full-clause parser. A keyword match alone is never enough
    // to infer a payment method, an exception or a rejected proof of purchase.
    enum Lookup {
        REFUND_METHOD_AND_DAYS, EXCHANGE_ITEMS_AND_EXCLUSIONS, WARRANTY_PHOTOCOPY;

        boolean answers(String text) {
            if (lines(text, 1).isEmpty()) return false;
            String source = text.strip().replaceAll("\\s+", " ");
            return switch (this) {
                case REFUND_METHOD_AND_DAYS -> REFUND.matcher(source).matches();
                case EXCHANGE_ITEMS_AND_EXCLUSIONS -> {
                    var header = CONDITIONS.matcher(source);
                    yield header.matches() && source.contains(" exchange")
                            && SEPARATOR.split(header.group(3), -1).length == 2;
                }
                case WARRANTY_PHOTOCOPY -> {
                    var proof = PROOF.matcher(source);
                    yield proof.matches() && "photocopy".equals(proof.group(2));
                }
            };
        }
    }

    static List<String> lines(String text, int citationNumber) {
        if (text == null || text.length() > 512 || citationNumber < 1 || citationNumber > 5) return List.of();
        String source = text.strip().replaceAll("\\s+", " ");
        if (QUALIFIER.matcher(source).find()) return List.of();
        String cite = " [" + citationNumber + "]។";
        var returns = RETURN_LIMIT.matcher(source);
        if (returns.matches()) {
            String limit = "ត្រូវស្នើបង្វិលទំនិញក្នុងរយៈពេល " + returns.group(1) + " ថ្ងៃ គិតចាប់ពីថ្ងៃទទួលទំនិញ";
            if (returns.group(2) == null) return List.of(limit + cite);
            String part = switch (returns.group(2)) {
                case "battery" -> "ថ្ម";
                case "keyboard" -> "ក្ដារចុច";
                default -> "អេក្រង់";
            };
            return List.of(limit + "។ មិនអាចបង្វិលទំនិញដែលបានប្ដូរ" + part + "រួចទេ" + cite);
        }
        var warranty = WARRANTY_LIMIT.matcher(source);
        if (warranty.matches()) {
            String unit = warranty.group(2).startsWith("month") ? "ខែ" : "ឆ្នាំ";
            return List.of("រយៈពេលធានាគឺ " + warranty.group(1) + " " + unit + " គិតចាប់ពីថ្ងៃទិញ" + cite);
        }
        var refund = REFUND.matcher(source);
        if (refund.matches()) {
            String number = refund.group(2);
            if (!Character.isDigit(number.charAt(0))) number = COUNT.get(number);
            if (number == null) return List.of();
            String method = switch (refund.group(1)) {
                case "issued as store credit" -> "ជាឥណទានសម្រាប់ទិញទំនិញក្នុងហាង";
                case "sent to the original debit card" -> "ទៅកាតឥណពន្ធដើម";
                default -> "ទៅកាតដែលបានប្រើទូទាត់ដំបូង";
            };
            return List.of("សងប្រាក់" + method + " ក្នុងរយៈពេល " + number + " ថ្ងៃធ្វើការ បន្ទាប់ពីការអនុម័ត" + cite);
        }
        var service = SERVICE.matcher(source);
        if (service.matches()) {
            String day = WEEKDAY.get(service.group(2));
            if (day == null) return List.of();
            return List.of("ការជួសជុលក្រោមការធានាធ្វើនៅផ្នែកសេវាខាង" + DIRECTION.get(service.group(1)) +
                    " រៀងរាល់ថ្ងៃ" + day + cite);
        }
        var items = ITEMS.matcher(source);
        if (items.matches()) {
            String required = parts(items.group(1));
            if (required != null) return List.of("ដើម្បីប្ដូរទំនិញ ត្រូវយក" + required + "មកជាមួយ" + cite);
        }
        var coverage = COVERAGE.matcher(source);
        if (coverage.matches()) {
            String nouns = parts(coverage.group(2));
            if (nouns == null) return List.of();
            return List.of(coverage.group(1).equals("covers") ? "ការធានាគ្របដណ្ដប់លើ" + nouns + cite
                    : "ការធានាមិនគ្របដណ្ដប់លើ" + nouns + "ទេ" + cite);
        }
        var proof = PROOF.matcher(source);
        if (proof.matches()) {
            String line = "ដើម្បីទាមទារការធានា ត្រូវបង្ហាញ" + INVOICES.get(proof.group(1));
            if (proof.group(2) == null) return List.of(line + cite);
            String rejected = switch (proof.group(2)) {
                case "card slip" -> "បង្កាន់ដៃបង់ប្រាក់តាមកាត";
                case "photocopy" -> "ច្បាប់ថតចម្លង";
                default -> "រូបថតអេក្រង់បញ្ជាក់ការផ្ទេរប្រាក់តាមធនាគារ";
            };
            return List.of(line + "។ " + rejected + "តែមួយមុខមិនគ្រប់គ្រាន់ទេ" + cite);
        }
        return conditions(source, cite);
    }
}
