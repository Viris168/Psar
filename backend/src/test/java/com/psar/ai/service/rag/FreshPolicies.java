package com.psar.ai.service.rag;

import java.util.*;

/** Synthetic catalog and two-page English policies. The catalog contains no policy answers. */
final class FreshPolicies {
    record Item(String code, String en, String km, int months, String excluded, int days, String proof) {
        String name() { return code+".pdf"; }
        String rule() { return en+" ("+code+") warranty: "+months+" months. Excludes "+excluded+"."; }
        String exception() { return en+" exchange within "+days+" days. Requires "+proof+"."; }
    }
    static final List<Item> DEV = List.of(
        new Item("AP81","Kettles","កំសៀវអគ្គិសនី",12,"scale",8,"a receipt"),
        new Item("SC62","Scooters","ម៉ូតូស្កូតឺ",6,"tires",3,"the manual"));
    static final List<Item> HOLDOUT = List.of(
        new Item("ZR85","Suitcases","វ៉ាលី",18,"scratches",9,"the tags"),
        new Item("JD46","Blenders","ម៉ាស៊ីនក្រឡុក",12,"the jar",6,"the lid"),
        new Item("NU37","Helmets","មួកសុវត្ថិភាព",8,"impact damage",4,"the visor"),
        new Item("VK93","Tents","តង់",24,"sun fading",11,"all poles"),
        new Item("GW27","Speakers","ធុងបាស",9,"moisture",5,"the cable"),
        new Item("XA65","Guitars","ហ្គីតា",15,"strings",8,"the case"),
        new Item("RB58","Mattresses","ពូក",36,"stains",14,"an intact seal"),
        new Item("YE44","Umbrellas","ឆ័ត្រ",4,"strong winds",7,"the sleeve"),
        new Item("QC71","Lamps","ចង្កៀង",10,"bulbs",3,"the shade"),
        new Item("SF86","Toasters","ម៉ាស៊ីនអាំងនំប៉័ង",20,"crumb trays",12,"the box"));

    static List<PolicyCases.Case> questions(List<Item> items) {
        var out=new ArrayList<PolicyCases.Case>();
        for (var item:items) {
            String e=item.en(), k=item.km(), code=item.code();
            boolean dev=items==DEV;
            var en=dev ? List.of("How long is the warranty for "+e+"?", "Warranty exceptions for "+code+"?",
                    "Exchange deadline for "+e+"?", "What must I bring to exchange "+e+"?",
                    e+" warranty and exchange terms?", "Is a refund offered for "+e+"?", e+" warranty fee?")
                    : List.of("For "+e+", how many months does the guarantee run?",
                    "Which damage or parts fall outside the warranty on "+code+"?",
                    "How quickly must I exchange "+e+" after purchase?",
                    "Before exchanging "+e+", what do the exchange rules require me to provide?",
                    "Compare the warranty period and exchange deadline for "+e+".",
                    "How soon would I get a refund on "+e+"?",
                    "Does the warranty on "+e+" include a courier pickup?");
            var km=dev ? List.of("តើ"+k+"មានការធានាប៉ុន្មានខែ?", "ការធានា "+code+" លើកលែងអ្វី?",
                    "អាចប្ដូរ"+k+"ក្នុងប៉ុន្មានថ្ងៃ?", "បើចង់ប្តូរ"+k+"ត្រូវយកអ្វីមក?",
                    "លក្ខខណ្ឌធានានិងប្តូរ"+k+"?", "តើអាចសងប្រាក់សម្រាប់"+k+"ទេ?", "ថ្លៃធានា"+k+"ប៉ុន្មាន?")
                    : List.of("បើទិញ"+k+" តើរយៈពេលធានាមានប៉ុន្មានខែ?",
                    "សម្រាប់ "+code+" តើអ្វីខ្លះដែលការធានាមិនគ្របដណ្តប់?",
                    "ក្រោយពេលទិញ"+k+" ខ្ញុំមានពេលប៉ុន្មានថ្ងៃដើម្បីប្ដូរវិញ?",
                    "ខ្ញុំចង់ប្តូរ"+k+" តើត្រូវភ្ជាប់អ្វីមកជាមួយ?",
                    "សូមប្រាប់រយៈពេលធានា និងកាលកំណត់ប្តូរ"+k+"វិញ។",
                    "ការសងប្រាក់សម្រាប់"+k+"ចំណាយពេលប៉ុន្មានថ្ងៃ?",
                    "ការធានា"+k+"មានសេវាក្រុមហ៊ុនដឹកជញ្ជូនមកយកដល់ផ្ទះទេ?");
            for (int i=0;i<7;i++) {
                Set<Integer> pages=switch(i) {
                    case 0,1 -> Set.of(1);
                    case 2,3 -> Set.of(2);
                    case 4 -> Set.of(1,2);
                    default -> Set.of();
                };
                out.add(new PolicyCases.Case("en",en.get(i),item.name(),pages));
                out.add(new PolicyCases.Case("km",km.get(i),item.name(),pages));
            }
            out.add(new PolicyCases.Case("mixed","សូមពន្យល់ warranty និង exchange សម្រាប់"+k,item.name(),Set.of(1,2)));
        }
        return List.copyOf(out);
    }
}
