package com.psar.ai.service.rag;
import java.util.*;
import com.psar.ai.service.rag.Retriever.*;
public class RuleChecks {
    static final List<Passage> pages=new ArrayList<>();
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    static void test(String query,String items,String expected,int count){
        var r=PolicyWriter.decode("{\"items\":["+items+"]}",pages,false,query);
        check(r.text().contains(expected)&&r.citations().size()==count);
    }
    static String render(String query,boolean km,String product,String topic,String facet){
        var item=Map.of("product",product,"topic",topic,"facet",facet);
        var raw=PolicyWriter.JSON.valueToTree(Map.of("items",List.of(item))).toString();
        var answer=PolicyWriter.decode(raw,pages,km,query);
        var rule=PolicyWriter.TABLE.get(product+"/"+topic);
        check(answer.citations().size()==1);
        var citation=answer.citations().getFirst();
        check((citation.title()+"#"+citation.page()).equals(rule.ref()));
        return answer.text();
    }
    static void scopeChecks(){
        // A broad extraction must not hide a narrower question.
        String booking=render("Does PK794 service take walk-ins or must I reserve a slot?",false,"PK794","service","schedule");
        check(booking.contains("do not confirm appointment") && booking.contains("Wednesdays"));
        String multiple=render("PK794: any cleaning fees and will it be ready today?",false,"PK794","service","schedule");
        check(multiple.contains("fees") && multiple.contains("same-day completion"));
        check(render("តើ PK794 ត្រូវណាត់ជាមុនទេ?",true,"PK794","service","schedule").contains("មិនបានបញ្ជាក់អំពីលក្ខខណ្ឌ"));
        check(render("Can the shop resend my SW925 invoice?",false,"SW925","invoice","proof").contains("invoice reissue"));
        check(render("SW925: is applying a screen protector a replacement?",false,"SW925","return_time","replaced").contains("alone does not replace"));
        check(render("Does SW683 count Sundays in the 11 days?",false,"SW683","return_time","deadline").contains("weekend"));
        check(render("តើឥណទានហាង AR456 មានសុពលភាពយូរប៉ុនណា?",true,"AR456","refund","time").contains("មិនបានបញ្ជាក់អំពីសុពលភាព"));
        for(String q:List.of("Which day is PK794 serviced?", "My notebook says PK794 goes to the north desk. Is that right?",
                "I am walking to the shop for my PK794. Which desk?"))
            check(!render(q,false,"PK794","service","schedule").contains("do not confirm"));
        check(!render("តើជួសជុល PK794 នៅថ្ងៃណា?",true,"PK794","service","schedule").contains("មិនបានបញ្ជាក់"));
        check(!render("Is a photocopy of my SW925 invoice enough?",false,"SW925","invoice","proof").contains("do not confirm"));
        check(!render("SW925 has a replaced screen",false,"SW925","return_time","replaced").contains("protector"));
    }
    static void recoveryChecks(){
        String refund="{\"items\":[{\"product\":\"FM637\",\"topic\":\"refund\",\"facet\":\"time\",\"days\":9}]}";
        String simple=PolicyWriter.decode(refund,pages,false,"FM637: how long are refunds?").text();
        check(simple.contains("nine business days") && !simple.contains("left until"));
        String elapsed=PolicyWriter.decode(refund,pages,false,"FM637 was approved 4 business days ago.").text();
        check(elapsed.contains("5 business day(s) left"));
        String ambiguous=PolicyWriter.decode(refund,pages,false,
                "FM637: approved 4 business days ago or 6 business days ago?").text();
        check(!ambiguous.contains("left until"));
        try{
            PolicyWriter.decode(refund.replace(":9",":8"),pages,false,"FM637 refund time?");
            throw new AssertionError("Unstated non-policy quantity accepted");
        }catch(IllegalArgumentException expected){}
        check(render("AR456: does a repeat repair count twice?",false,"AR456","cable","allowance")
            .contains("how repeat repairs count"));
        check(render("When does the SunLily warranty start?",false,"SL253","warranty_time","other")
            .contains("from purchase"));
        check(render("Will a partly faded SW683 sticker work?",false,"SW683","serial","partial_label")
            .contains("partially readable"));
        check(render("SW683: my serial sticker fell off.",false,"SW683","serial","partial_label")
            .contains("missing serial label"));
        check(render("Can I use a non-original FM637 tank?",false,"FM637","exchange_items","substitute")
            .contains("do not confirm"));
        test("Is my SW925 covered?",
            "{\"product\":\"SW925\",\"topic\":\"special_circumstance\",\"facet\":\"modified_plug\"}",
            "do not confirm",0);
    }
    static void replayOther() throws java.io.IOException {
        int passed=0;
        for(var row:PolicyWriter.JSON.readTree(System.in)){
            String id=row.get(0).asText();
            try{
                var answer=PolicyWriter.decode(row.get(3).asText(),pages,id.endsWith("-km"),row.get(2).asText());
                var refs=answer.citations().stream().map(c->c.title()+"#"+c.page()).toList();
                String forbidden=row.get(6).asText();
                if(new HashSet<>(refs).equals(Set.of(row.get(4).asText().split(",")))
                        && answer.text().contains(row.get(5).asText())
                        && (forbidden.isEmpty()||!answer.text().contains(forbidden))){
                    passed++;
                    continue;
                }
            }catch(IllegalArgumentException invalid){
                System.err.println(invalid.getMessage());
            }
            System.err.println("Miss: "+id+" run "+row.get(1));
        }
        System.out.println(passed+"/38 other saved policy checks passed");
        check(passed==38);
    }
    static void replayGaps() throws java.io.IOException {
        int passed=0;
        for(var row:PolicyWriter.JSON.readTree(System.in)){
            boolean km=row.get(0).asText().endsWith("-km");
            String raw=row.get(3).asText();
            var item=PolicyWriter.JSON.readTree(raw).get("items").get(0);
            var rule=PolicyWriter.TABLE.get(item.get("product").asText()+"/"+item.get("topic").asText());
            var answer=PolicyWriter.decode(raw,pages,km,row.get(2).asText());
            boolean protector=row.get(4).asText().equals("alone does not replace");
            String gap=km?"ឯកសារមិនបានបញ្ជាក់អំពី":"The documents do not confirm ";
            var citation=answer.citations().getFirst();
            if(!answer.text().contains(row.get(4).asText()) || answer.text().contains(gap)==protector
                    || answer.citations().size()!=1 || !(citation.title()+"#"+citation.page()).equals(rule.ref()))
                throw new AssertionError(row.get(0)+" run "+row.get(1));
            passed++;
        }
        check(passed==37);
        System.out.println("37 saved policy checks passed");
    }
    public static void main(String[] args) throws java.io.IOException {
        for(var r:PolicyWriter.TABLE.values()){
            String[] a=r.ref().split("#");
            pages.add(new Passage(new Citation(UUID.randomUUID(),0,a[0],Integer.parseInt(a[1])),r.en()));
        }
        if(args.length==1 && args[0].equals("--gaps"))replayGaps();
        if(args.length==1 && args[0].equals("--other"))replayOther();
        scopeChecks();
        recoveryChecks();
        String ret="{\"product\":\"SW683\",\"topic\":\"return_time\",\"facet\":\"deadline\"}";
        var disputed=PolicyWriter.decode("{\"items\":["+ret.replace("}",",\"days\":11}")+"]}",pages,false,
                "SW683: do weekends count toward the 11 days?");
        check(disputed.text().contains("weekend") && !disputed.text().contains("Day 11"));
        test("SW683 SW925",ret+","+ret.replace("683","925"),"13 more",2);
        test("SW683",ret.replace("deadline","substitute"),"do not confirm",1);
        test("SW683",ret.replace("deadline","other"),"do not confirm",0);
        test("SW925",ret,"do not confirm",0);
        test("SL253 May 2024","{\"product\":\"SL253\",\"topic\":\"warranty_time\",\"facet\":\"duration\",\"start\":\"2024-05\"}","December 2025",1);
        test("AR456 one repair","{\"product\":\"AR456\",\"topic\":\"cable\",\"facet\":\"allowance\",\"used\":1,\"next\":1}","1 free",1);
        // A possible next repair must not hide today's balance.
        String repairs="{\"items\":[{\"product\":\"AR456\",\"topic\":\"cable\",\"facet\":\"allowance\",\"used\":2,\"next\":1}]}";
        var balance=PolicyWriter.decode(repairs,pages,true,"កាស AmberRing ខ្ញុំជួសខ្សែឥតគិតថ្លៃពីរដងហើយ។");
        check(balance.text().contains("ឥឡូវនៅសល់ 1 ដង") && balance.text().contains("នៅសល់ 0 ដង")
            && balance.citations().size()==1);
        var exhausted=PolicyWriter.decode(repairs.replace("\"used\":2","\"used\":3"),pages,false,"AR456 three repairs");
        check(exhausted.text().contains("0 free") && !exhausted.text().contains("-1 free"));
        String dated="{\"product\":\"SL253\",\"topic\":\"warranty_time\",\"facet\":\"duration\",\"start\":\"2025-03\",\"months\":19}";
        test("SunLily purchased in March 2025",dated,"October 2026",1);
        try {test("SunLily purchased in March 2025",dated.replace("19","18"),"",1);throw new AssertionError();}
        catch(IllegalArgumentException expected){}
        try {test("SunLily purchased in April 2025",dated,"",1);throw new AssertionError();}
        catch(IllegalArgumentException expected){}
        String end=dated.replace("\"months\":19","\"end\":\"2026-10\"");
        test("SunLily purchased in March 2025",end,"October 2026",1);
        try {test("SunLily purchased in March 2025",end.replace("2026-10","2026-11"),"",1);throw new AssertionError();}
        catch(IllegalArgumentException expected){}
        for(var bad:List.of("{}",ret.replace("}",",\"text\":\"unsupported\"}"),ret.replace("}",",\"days\":12}"))){
            try{test("SW683",bad,"",0);throw new AssertionError();}catch(IllegalArgumentException ok){}
        }
        pages.set(0,new Passage(pages.getFirst().source(),"changed"));
        try{PolicyWriter.bind(pages);throw new AssertionError();}catch(IllegalStateException ok){}
        System.out.println("Structured rules passed");
    }
}
