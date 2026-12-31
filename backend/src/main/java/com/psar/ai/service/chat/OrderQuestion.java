package com.psar.ai.service.chat;

import java.util.Locale;
import java.util.ArrayList;
import java.util.UUID;
import java.util.regex.Pattern;

/** A private order reference never becomes a policy search string. */
record OrderQuestion(UUID order, String topic, boolean followUp) {
    static final Pattern ID = Pattern.compile("(?i)\\b[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}\\b");
    private static final Pattern ORDER = Pattern.compile("(?iu)\\b(?:order|orders|shipped|delivered|delivery status)\\b|បញ្ជាទិញ|ដឹកជញ្ជូន");
    private static final Pattern ORDER_REFERENCE = Pattern.compile("(?iu)\\borders?\\b|បញ្ជាទិញ");
    // Project only known policy facets, never a free-form fragment containing private
    // names, dates, addresses, transaction identifiers or courier details.
    private record Facet(Pattern pattern, String publicText) {
        Facet(String expression, String publicText) {
            this(Pattern.compile("(?iu)" + expression), publicText);
        }
    }
    private static final java.util.List<Facet> FACETS = java.util.List.of(
            new Facet("\\bcover(?:age|ed|s)?\\b|គ្របដណ្ដប់|គ្របដណ្តប់", "coverage"),
            new Facet("\\bexceptions?\\b|\\bexclusions?\\b|ករណីលើកលែង", "exceptions"),
            new Facet("\\brestrictions?\\b|ការកំណត់", "restrictions"),
            new Facet("\\b(?:paperwork|documents?|invoice|receipt|proof of purchase)\\b|ឯកសារ|វិក្កយបត្រ|បង្កាន់ដៃ", "claim paperwork"),
            new Facet("\\bhow many days\\b|ប៉ុន្មានថ្ងៃ", "how many days"),
            new Facet("\\bhow many months\\b|ប៉ុន្មានខែ", "how many months"),
            new Facet("\\bhow many weeks\\b|ប៉ុន្មានសប្តាហ៍|ប៉ុន្មានសប្ដាហ៍", "how many weeks"),
            new Facet("\\bhow many years\\b|ប៉ុន្មានឆ្នាំ", "how many years"),
            new Facet("\\b(?:how long|deadline|cutoff)\\b|កាលកំណត់", "time limit"),
            new Facet("\\b(?:replaced|replacement|changed|modified|altered)\\b|ប្ដូរ|ប្តូរ|កែប្រែ", "replaced"),
            new Facet("\\b(?:keyboard|keypad)\\b|ក្តារចុច|ក្ដារចុច", "keyboard"),
            new Facet("\\b(?:screen|display)\\b|អេក្រង់", "display"),
            new Facet("\\bhinges?\\b|ហ៊ីង", "hinge"),
            new Facet("\\bbatter(?:y|ies)\\b|ថ្ម", "battery"),
            new Facet("\\b(?:charger|adapter)\\b|ឧបករណ៍សាក", "charger"),
            new Facet("\\b(?:damaged|broken|faulty|defective)\\b|ខូច", "damage or defect"),
            new Facet("\\b(?:opened|unsealed)\\b|បើកប្រអប់", "opened"),
            new Facet("\\bused\\b|ប្រើរួច", "used"),
            new Facet("\\b(?:fees?|charges?|costs?|postage)\\b|ថ្លៃ|ចំណាយ", "fees"),
            new Facet("\\b(?:shipping|postage)\\s+(?:fees?|charges?|costs?)\\b|ថ្លៃដឹកជញ្ជូន", "return shipping costs"));
    private static final Pattern FOLLOW = Pattern.compile("(?iu)\\b(?:it|this|that|them)\\b|វា|នេះ");

    static OrderQuestion parse(String text, String language) {
        var q = text.toLowerCase(Locale.ROOT);
        boolean km = language.equals("km");
        String topic;
        if (q.contains("warrant") || q.contains("ធានា")) topic = km ? "គោលការណ៍ធានា" : "warranty policy";
        else if (q.contains("refund") || q.contains("សងប្រាក់")) topic = km ? "គោលការណ៍សងប្រាក់" : "refund policy";
        else if (q.contains("return") || q.contains("បង្វិល") || q.contains("ប្រគល់ត្រឡប់"))
            topic = km ? "គោលការណ៍បង្វិលទំនិញ និងករណីលើកលែង" : "return policy eligibility, time limit and exceptions";
        else return null;
        boolean explicit = ORDER.matcher(text).find();
        if (!explicit && !FOLLOW.matcher(text).find()) return null;
        var ids = ID.matcher(text);
        UUID id = ids.find() ? UUID.fromString(ids.group()) : null;
        if (id != null && ids.find()) return new OrderQuestion(null,topic,false);
        // A pronoun alone must not replace an explicit policy subject with a prior order.
        if (id == null && !ORDER_REFERENCE.matcher(text).find()
                && com.psar.ai.service.rag.PolicyAnswers.hasProductScope(text)) return null;
        // The terms describe the policy intent only. Use a fixed vocabulary rather
        // than forwarding the original mixed private-order message.
        var facets = new ArrayList<String>();
        for (var facet : FACETS)
            if (facet.pattern().matcher(text).find() && !topic.contains(facet.publicText()))
                facets.add(facet.publicText());
        // Keep component/action together, not as a second product subject.
        if (facets.remove("replaced")) {
            var component = java.util.List.of("keyboard","display","hinge","battery","charger").stream()
                    .filter(facets::contains).findFirst();
            if (component.isPresent()) {
                facets.remove(component.get());
                facets.add("replaced " + component.get());
            } else facets.add("replaced");
        }
        if (!facets.isEmpty()) topic += " " + String.join(" and ", facets);
        return new OrderQuestion(id,topic,!explicit && id == null);
    }
}
