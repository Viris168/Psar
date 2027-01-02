package com.psar.ai.service.rag;

import com.psar.ai.service.rag.Retriever.Passage;
import java.util.List;
import java.util.regex.Pattern;

/** Check the requested attribute independently of the truth of a proposed value. */
final class PolicyFocus {
    private PolicyFocus() {}

    private record Attribute(Pattern asked, Pattern evidence) {
        Attribute(String asked, String evidence) {
            this(Pattern.compile("(?iu)"+asked), Pattern.compile("(?iu)"+evidence));
        }
    }

    private static final String WEEKDAY="(?:mon|tues|wednes|thurs|fri|satur|sun)days?\\b|ថ្ងៃ(?:ចន្ទ|អង្គារ|ពុធ|ព្រហស្បតិ៍|សុក្រ|សៅរ៍|អាទិត្យ)";
    private static final String EN_PLACE="\\b(?:desks?|counter|location|branch|office|address|service cent(?:er|re))\\b";
    private static final String PLACE=EN_PLACE+"|ផ្នែកសេវា|ទីតាំង|ការិយាល័យ";
    // A weekday is a schedule, not a measurement of elapsed time.
    private static final String DURATION="\\b(?:how many|number of|in|within|for) (?:business |working |calendar )?"
            +"(?:days|weeks|months|years)\\b|ប៉ុន្មាន(?:ថ្ងៃ|ខែ|ឆ្នាំ|សប្តាហ៍|សប្ដាហ៍)";
    private static final String TERM="\\b(?:\\d+|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve)\\s+"
            +"(?:business |working |calendar )?(?:days?|weeks?|months?|years?)\\b|lifetime|perpetual|[0-9០-៩]+ *ថ្ងៃ|[0-9០-៩]+ *(?:ខែ|ឆ្នាំ)";
    private static final String TRANSFER="\\b(?:transfer(?:s|red|ring|able|ability)?|assignable|new owner|second owner|original (?:owner|purchaser) only)\\b|ផ្ទេរ|ម្ចាស់ថ្មី";
    private static final Attribute DOCUMENT=new Attribute(
            "which (?:document|card)|what (?:paperwork|card)|ឯកសារមួយណា|បណ្ណអ្វី",
            "invoice|receipt|certificate|permit|form|voucher|document|វិក្កយបត្រ|ឯកសារ");
    // A free allowance alone says nothing about the price of further service.
    private static final Attribute PRICE=new Attribute("\\b(?:how much .{0,80}(?:charge|cost|pay)|(?:price|cost|fee) (?:of|for)|what(?:'s| is) the price)\\b"
                    +"|(?:តម្លៃ|ចំណាយ|ថ្លៃ)\\s*(?:អស់|ចំនួន)?\\s*ប៉ុន្មាន|តើ.{0,30}ប៉ុន្មានរៀល",
                    "(?:[$€£៛]|USD|KHR)\\s*[0-9០-៩]|[0-9០-៩]\\s*(?:USD|KHR|dollars?|riel|រៀល|ដុល្លារ|៛|%)"
                    +"|(?:costs?|fees?|price|charge)\\s*(?:is|of|:)?\\s*[0-9០-៩]|no (?:additional |extra )?(?:charge|fee|cost)");
    private static final List<Attribute> ATTRIBUTES=List.of(
            DOCUMENT,
            new Attribute(TRANSFER,TRANSFER+"|non-transferable|only (?:the )?original (?:buyer|owner|purchaser)"),
            new Attribute("opening hours?|what (?:time|hour)|when .{0,36}open|ម៉ោងប៉ុន្មាន",
                    "\\b(?:[0-9]{1,2}:[0-9]{2}|[0-9]{1,2} *(?:am|pm)|noon|midnight|24 hours)\\b|ម៉ោង *[0-9០-៩]"),
            new Attribute("which weekday|what day|"+WEEKDAY+"|ថ្ងៃអ្វី",WEEKDAY+"|weekdays?|weekends?|daily|every day|រៀងរាល់ថ្ងៃ"),
            new Attribute("where .{0,60}(?:repair|service)|(?:which|what|north|south|east|west) .{0,24}"+EN_PLACE+"|នៅទីណា|ទីតាំង|ផ្នែក(?:សេវា|ខាង)",PLACE+"|online|mail.in|service point"),
            new Attribute("how long|duration|time limit|deadline|រយៈពេល|កាលកំណត់|"+DURATION+"|"+TERM+"|សប្តាហ៍|សប្ដាហ៍",TERM),
            new Attribute("replaced (?:screen|display)|ប្[ដត]ូរ *អេក្រង់","(?:screen|display)|អេក្រង់"),
            new Attribute("which parts|what parts .*cover|what does .*cover|គ្រឿងបន្លាស់ណា",
                    "covers?|includes?|excludes?|គ្របដណ្ដប់|រ៉ាប់រង"),
            new Attribute("\\bplugs?\\b|ឌុយ","\\bplugs?\\b|ឌុយ"),
            new Attribute("serial (?:number|label|sticker)|លេខស៊េរី","serial|លេខស៊េរី"),
            new Attribute("photocop|ថតចម្លង","photocop|original (?:digital |sales )?invoice|ថតចម្លង|ច្បាប់ដើម"));

    private static List<Attribute> requested(String query) {
        var fields=new java.util.ArrayList<Attribute>();
        if (PRICE.asked.matcher(PolicyVocabulary.withoutPaymentAndFreePhrases(query)).find()) fields.add(PRICE);
        for (var attr:ATTRIBUTES) if (attr.asked.matcher(query).find()) fields.add(attr);
        for (var subject:KhmerPolicySummary.subjects(query)) fields.add(new Attribute(subject,subject));
        return fields;
    }

    static List<Passage> correction(String query,List<Passage> pages,PolicyVocabulary.Match scope) {
        var asked=requested(query);
        boolean items=PolicyEvidence.asksForItems(query);
        if ((asked.isEmpty() && !items) || scope==null || !scope.scoped() || scope.ambiguous()
                || scope.codes().size()!=1 || query.length()>280 || PolicyDeadline.asksTiming(query))
            return List.of();
        // Only a unique, self-contained rule can correct a proposed value directly.
        // More complex questions still need the selector and completeness checks.
        var exact=pages.stream().filter(p->scope.supports(p.text()))
                .filter(p->!items || PolicyEvidence.statesRequirements(p.text()))
                .filter(p->asked.stream().allMatch(a->matches(a,p.text()))).toList();
        return exact.size()==1 ? exact : List.of();
    }

    private static boolean matches(Attribute a,String text) {
        return a.evidence.matcher(text).find() ||
                (a==DOCUMENT && PolicyEvidence.documentCard(text));
    }

    static boolean answers(String query,List<Passage> selected) {
        for (var attr:requested(query)) {
            if (selected.stream().noneMatch(p->matches(attr,p.text()))) return false;
        }
        return true;
    }
}
