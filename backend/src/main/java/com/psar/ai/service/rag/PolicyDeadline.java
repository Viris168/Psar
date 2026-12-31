package com.psar.ai.service.rag;

import com.psar.ai.service.rag.Retriever.Passage;

import java.time.LocalDate;
import java.time.DateTimeException;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.regex.Pattern;

/** Compare explicit elapsed quantities to explicit sourced limits. This is timing
 * only, not individual eligibility; no conversion between incomparable units
 * or invented receipt, dispatch, activation or cutoff event is allowed.
 */
final class PolicyDeadline {
    private PolicyDeadline() {}
    private static final Map<String,Integer> NUMBERS=Map.ofEntries(
            Map.entry("one",1),Map.entry("first",1),Map.entry("two",2),Map.entry("second",2),
            Map.entry("three",3),Map.entry("third",3),Map.entry("four",4),Map.entry("fourth",4),
            Map.entry("five",5),Map.entry("fifth",5),Map.entry("six",6),Map.entry("sixth",6),
            Map.entry("seven",7),Map.entry("seventh",7),Map.entry("eight",8),Map.entry("eighth",8),
            Map.entry("nine",9),Map.entry("ninth",9),Map.entry("ten",10),Map.entry("tenth",10),
            Map.entry("eleven",11),Map.entry("eleventh",11),Map.entry("twelve",12),Map.entry("twelfth",12),
            Map.entry("thirteen",13),Map.entry("thirteenth",13),Map.entry("fourteen",14),Map.entry("fourteenth",14),
            Map.entry("fifteen",15),Map.entry("fifteenth",15),Map.entry("sixteen",16),Map.entry("sixteenth",16),
            Map.entry("seventeen",17),Map.entry("seventeenth",17),Map.entry("eighteen",18),Map.entry("eighteenth",18),
            Map.entry("nineteen",19),Map.entry("nineteenth",19),Map.entry("twenty",20),Map.entry("twentieth",20));
    private static final String NUMBER="(?:[0-9]{1,4}|"+String.join("|",NUMBERS.keySet())+")";
    private static final String UNIT="(?:hours?|days?|weeks?|weekends?|months?|years?)";
    private static final String KM_UNIT="(?:ម៉ោង|ថ្ងៃ|សប្តាហ៍|សប្ដាហ៍|ចុងសប្តាហ៍|ចុងសប្ដាហ៍|ខែ|ឆ្នាំ)";
    private static final Pattern ELAPSED=Pattern.compile(
            "(?iu)\\b("+NUMBER+")\\s+("+UNIT+")\\b|\\b("+UNIT+")\\s+("+NUMBER+")\\b"
                    +"|("+KM_UNIT+")\\s*(?:ទី)?\\s*([0-9]{1,4})(?![0-9])"
                    +"|(?<![a-z0-9.-])([0-9]{1,4})\\s*("+KM_UNIT+")");
    private static final Pattern LIMIT=Pattern.compile(
            "(?iu)\\b(?:within|no later than|ends?(?:\\s+at)?|expires?(?:\\s+at)?|"
                    +"lasts?|up to|limited to(?: the first)?|by)\\s+(?:the first\\s+)?"
                    +"(?:(?<n>"+NUMBER+")\\s+(?<u>"+UNIT+")|(?<u2>"+UNIT+")\\s+(?<n2>"+NUMBER+"))\\b");
    private static final Pattern ELAPSED_INTENT=Pattern.compile(
            "(?iu)\\b(?:after|on|at|already|ago|still|late|include|possible|elapsed|passed|since|has been|miss(?:ed)?|now)\\b"
                    +"|បន្ទាប់ពី|កន្លង|ហើយ|នៅមាន|នៅតែ|ដល់|ទី");
    private static final String ISO_DATE="(?<![0-9])[0-9]{4}-[0-9]{2}-[0-9]{2}(?![0-9])";
    private static final Pattern EXPLICIT_DATE=Pattern.compile(ISO_DATE);
    private static final String OPTIONAL_MODEL="(?:\\s+[a-z][a-z0-9.-]{0,48}[0-9][a-z0-9.-]*)?";
    private static final Pattern DATE_QUERY=Pattern.compile(
            "(?iu)(?:\\b(?:received|receipt|arrived|delivered|delivery)"+OPTIONAL_MODEL+"(?: on)?\\s+|ទទួល(?:បាន)?"+OPTIONAL_MODEL+"\\s*(?:នៅ)?\\s*(?:ថ្ងៃ(?:ទី)?)?\\s*)("+ISO_DATE+")"
            +"[^!?]{0,120}?(?:\\b(?:return(?:ed)?(?: request)?|send(?: it)? back)(?: on)?\\s+"
            +"|(?:បង្វិល|ប្រគល់ត្រឡប់)(?:ទំនិញ)?(?:វិញ)?\\s*(?:នៅ)?\\s*ថ្ងៃ(?:ទី)?\\s*)("+ISO_DATE+")");
    private static final Pattern KM_AGO=Pattern.compile(
            "(?iu)ទទួល(?:បាន)?"+OPTIONAL_MODEL+"\\s*(?:កាលពី\\s*)?[0-9]{1,4}\\s*ថ្ងៃ\\s*មុន");
    private static final Pattern RECEIPT=Pattern.compile("(?iu)\\b(?:from|after|of) (?:the )?(?:receipt|delivery)\\b");
    private static final Pattern RECEIPT_QUERY=Pattern.compile("(?iu)\\b(?:receipt|received|arrived|delivered|delivery)\\b|ទទួល");
    // Do not compare elapsed quantities tied to an explicitly different event.
    // Calendar dates are currently supported only for receipt/delivery returns.
    private static final Pattern OTHER_ANCHOR=Pattern.compile(
            "(?iu)\\b(?:from|after|since|of)\\s+(?:the\\s+)?(?:dispatch|shipping|shipment|purchase|activation|approval|payment)\\b"
            +"|(?:បន្ទាប់ពី|ចាប់ពី|គិតពី|បាន)(?:ការ)?(?:ទិញ|បង់ប្រាក់|ផ្ញើ|អនុម័ត)");
    private static final Pattern FORTNIGHT=Pattern.compile("(?iu)\\b(?:a|one)\\s+fortnight\\b");
    private static final Map<String,String> KM_COUNTS=Map.of(
            "មួយ","1","ពីរ","2","បី","3","បួន","4","ប្រាំ","5","ប្រាំមួយ","6",
            "ប្រាំពីរ","7","ប្រាំបី","8","ប្រាំបួន","9","ដប់","10");
    private static final Pattern KM_COUNT=Pattern.compile(
            "(^|\\s|បានទទួល|បន្ទាប់ពី|កន្លង|រយៈពេល|អស់)(ប្រាំមួយ|ប្រាំពីរ|ប្រាំបី|ប្រាំបួន|មួយ|ពីរ|បី|បួន|ប្រាំ|ដប់)(?=\\s*"+KM_UNIT+")");

    private static String normalizeTime(String query) {
        String text=FORTNIGHT.matcher(asciiDigits(query)).replaceAll("2 weeks");
        return KM_COUNT.matcher(text).replaceAll(m->m.group(1)+KM_COUNTS.get(m.group(2)));
    }

    private record Amount(int number,String unit) {
        String en() { return number+" "+unit+(number==1?"":"s"); }
        String km() { return number+" "+switch(unit) {
            case "hour"->"ម៉ោង"; case "day"->"ថ្ងៃ"; case "week"->"សប្តាហ៍";
            case "weekend"->"ចុងសប្តាហ៍"; case "month"->"ខែ"; default->"ឆ្នាំ";
        }; }
    }

    private static String asciiDigits(String s) {
        var result=new StringBuilder();
        for (int i=0;i<s.length();i++) {
            char c=s.charAt(i);
            result.append(c>='០' && c<='៩'?(char)('0'+c-'០'):c);
        }
        return result.toString();
    }
    private static Amount amount(String number,String unit) {
        String n=number.toLowerCase(Locale.ROOT);
        int value=n.matches("[0-9]+")?Integer.parseInt(n):NUMBERS.get(n);
        String u=switch(unit.toLowerCase(Locale.ROOT)) {
            case "ម៉ោង"->"hour"; case "ថ្ងៃ"->"day"; case "សប្តាហ៍","សប្ដាហ៍"->"week";
            case "ចុងសប្តាហ៍","ចុងសប្ដាហ៍"->"weekend"; case "ខែ"->"month"; case "ឆ្នាំ"->"year";
            default->unit.toLowerCase(Locale.ROOT).replaceFirst("s$","");
        };
        return new Amount(value,u);
    }

    static boolean asksTiming(String query) {
        String q=normalizeTime(query);
        return KM_AGO.matcher(q).find() || DATE_QUERY.matcher(q).find() || (ELAPSED_INTENT.matcher(q).find() && ELAPSED.matcher(q).find());
    }

    private static Optional<Amount> elapsed(String query,String source) {
        String q=normalizeTime(query);
        var date=DATE_QUERY.matcher(q);
        if (EXPLICIT_DATE.matcher(q).find()) {
            if (!date.find() || OTHER_ANCHOR.matcher(q).find() || !RECEIPT.matcher(source).find()
                    || ELAPSED.matcher(EXPLICIT_DATE.matcher(q).replaceAll(" ")).find()) return Optional.empty();
            try {
                long days=ChronoUnit.DAYS.between(LocalDate.parse(date.group(1)),LocalDate.parse(date.group(2)));
                if (days<0 || days>9999 || EXPLICIT_DATE.matcher(q).results().count()!=2) return Optional.empty();
                return Optional.of(new Amount((int)days,"day"));
            } catch (DateTimeException invalid) { return Optional.empty(); }
        }
        if (q.contains("កាលពី") || q.matches("(?s).*ថ្ងៃ\\s*មុន.*")) {
            if (!KM_AGO.matcher(q).find()) return Optional.empty();
        } else if (!ELAPSED_INTENT.matcher(q).find()) return Optional.empty();
        if (RECEIPT_QUERY.matcher(q).find() && !RECEIPT.matcher(source).find()) return Optional.empty();
        if (OTHER_ANCHOR.matcher(q).find()) return Optional.empty();
        var found=ELAPSED.matcher(q);
        if (!found.find()) return Optional.empty();
        Amount result;
        if (found.group(1)!=null) result=amount(found.group(1),found.group(2));
        else if (found.group(3)!=null) result=amount(found.group(4),found.group(3));
        else if (found.group(5)!=null) result=amount(found.group(6),found.group(5));
        else result=amount(found.group(7),found.group(8));
        return found.find()?Optional.empty():Optional.of(result);
    }

    static Optional<String> compare(String query,List<Passage> passages,boolean km) {
        if (passages.isEmpty() || passages.stream().map(p->p.source().documentId()).distinct().count()!=1)
            return Optional.empty();
        Amount limit=null;
        String source=null;
        int ref=0;
        boolean inclusive=true;
        for (int i=0;i<passages.size();i++) {
            String text=passages.get(i).text();
            var bounds=LIMIT.matcher(asciiDigits(text));
            while (bounds.find()) {
                // Do not reinterpret an exclusion such as "not within 5 days"
                // or a hypothetical example as a policy allowance.
                if (Pattern.compile("(?iu)\\b(?:not|never|except|unless|example|hypothetical)\\b")
                        .matcher(text.substring(0,bounds.start())).find()) return Optional.empty();
                Amount candidate=bounds.group("n")!=null
                        ?amount(bounds.group("n"),bounds.group("u")):amount(bounds.group("n2"),bounds.group("u2"));
                if (limit!=null && !limit.equals(candidate)) return Optional.empty();
                // Only explicit inclusive wording establishes whether equality
                // meets the stated timing limit; "ends at" alone is ambiguous.
                inclusive &= bounds.group().toLowerCase(Locale.ROOT)
                        .matches("^(within|no later than|up to|by)\\s+.*");
                if (limit==null) { limit=candidate; source=text; ref=i+1; }
            }
        }
        if (limit==null) return Optional.empty();
        var elapsed=elapsed(query,source);
        if (elapsed.isEmpty()) return Optional.empty();
        Amount time=elapsed.get();
        // Only convert fixed calendar weeks for a shared, explicit receipt anchor.
        if (time.unit().equals("week") && limit.unit().equals("day")
                && RECEIPT_QUERY.matcher(query).find() && RECEIPT.matcher(source).find())
            time=new Amount(time.number()*7,"day");
        if (!limit.unit().equals(time.unit())) return Optional.empty();
        int relation=Integer.compare(time.number(),limit.number());
        var difference=new Amount(Math.abs(time.number()-limit.number()),time.unit());
        String label=" ["+ref+"]";
        if (km) {
            return Optional.of("ការប្រៀបធៀបរយៈពេល៖ "+time.km()+
                    (relation<0?" តិចជាងកំណត់ ":relation>0?" លើសកំណត់ ":" ស្មើនឹងកំណត់ ")+limit.km()+label+
                    (relation==0?"":" (ខុសគ្នា "+difference.km()+")")+
                    (relation==0 || !RECEIPT_QUERY.matcher(query).find() ? "" :
                            (relation<0?"។ នៅសល់ ":"។ ហួសកំណត់ ")+difference.km())+
                    (relation==0 && inclusive?"។ តាមកំណត់រយៈពេលនេះ សំណើនៅទាន់ពេល":"")+
                    "។ នេះជាការគណនារយៈពេលប៉ុណ្ណោះ។ ត្រូវផ្ទៀងផ្ទាត់ពេលចាប់ផ្តើមរាប់ និងលក្ខខណ្ឌផ្សេងទៀតក្នុងឯកសារ។");
        }
        return Optional.of("Timing comparison: "+time.en()+
                (relation<0?" is before the stated limit of ":relation>0?" exceeds the stated limit of ":" equals the stated limit of ")+
                limit.en()+label+(relation==0?"":" by "+difference.en())+
                (relation==0 && inclusive?". The request is on time under the stated inclusive limit":"")+
                ". This compares timing only; verify the start event, exact cutoff and other cited conditions.");
    }
}
