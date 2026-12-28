package com.psar.ai.service.rag;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Frozen synthetic fixtures, not store policy. Each named file is an independent family. */
final class PolicyCases {
    record Family(String code,String en,String km,String limit,String condition) {
        String name() { return code+".pdf"; }
        String rule() { return en+" ("+code+") returns are accepted within "+limit+" days of delivery."; }
        String exception() { return en+" ("+code+") return condition: "+condition+"."; }
    }
    static final List<Family> FAMILIES=List.of(
        new Family("L14","Laptops","កុំព្យូទ័រយួរដៃ","7","the box must remain unopened"),
        new Family("B21","Bicycles","កង់","14","the bicycle must be unassembled"),
        new Family("P30","Phones","ទូរស័ព្ទ","5","activation voids the return"),
        new Family("H42","Headphones","កាស","3","the hygiene seal must be intact"),
        new Family("D52","Desks","តុ","10","custom sizes are excluded"),
        new Family("F63","Fans","កង្ហារ","12","include the remote"),
        new Family("C74","Cameras","ម៉ាស៊ីនថត","8","include the lens cap"),
        new Family("W80","Watches","នាឡិកាដៃ","15","engraved items are excluded"),
        new Family("K91","Keyboards","ក្ដារចុច","6","all keycaps must be present"),
        new Family("M02","Monitors","អេក្រង់","9","return the original stand")
    );
    record Case(String language,String question,String file,Set<Integer> pages) {}
    static List<Case> cases() {
        var result=new ArrayList<Case>();
        for (var f:FAMILIES) {
            for (String lang:List.of("en","km")) {
                boolean en=lang.equals("en");
                String name=en?f.en():f.km();
                var questions=en?List.of("How many days do I have to return "+name+"?",
                        "What is the return condition for "+name+"?",
                        "Return policy for "+f.code()+" including exceptions",
                        name+" returns: when is the deadline and what restrictions apply?",
                        "Does the return clock for "+name+" start at delivery?",
                        "What does the warranty policy for "+name+" cover?",
                        "Which carrier collects "+name+" under the return policy?")
                    :List.of("តើអាចបង្វិល"+name+"វិញក្នុងរយៈពេលប៉ុន្មានថ្ងៃ?",
                        "តើការបង្វិល"+name+"មានលក្ខខណ្ឌអ្វីខ្លះ?",
                        "គោលការណ៍បង្វិលទំនិញ "+f.code()+" និងករណីលើកលែង",
                        "តើការបង្វិល"+name+"មានកាលកំណត់និងលក្ខខណ្ឌអ្វីខ្លះ?",
                        "តើរយៈពេលបង្វិល"+name+"ចាប់ផ្តើមពេលទទួលទំនិញឬ?",
                        "តើការធានា"+name+"គ្របដណ្ដប់អ្វីខ្លះ?",
                        "តើក្រុមហ៊ុនណាទទួលយក"+name+"ពេលបង្វិលវិញ?");
                for (int i=0;i<questions.size();i++) {
                    Set<Integer> pages=switch(i) {
                        case 0,4 -> Set.of(1);
                        case 1 -> Set.of(2);
                        case 2,3 -> Set.of(1,2);
                        default -> Set.of();
                    };
                    result.add(new Case(lang,questions.get(i),f.name(),pages));
                }
            }
            result.add(new Case("mixed","គោលការណ៍ return policy for "+f.en()+" និងលក្ខខណ្ឌ",f.name(),Set.of(1,2)));
        }
        return result;
    }
}
