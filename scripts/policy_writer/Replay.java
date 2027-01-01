package com.psar.ai.service.rag;

import com.psar.ai.service.rag.Retriever.*;
import java.util.*;
import java.nio.file.*;
import com.fasterxml.jackson.databind.ObjectMapper;

public class Replay {
    public static void main(String[] args) throws Exception {
        var parser=new ObjectMapper();
        int count=0, blocked=0;
        try(var files=Files.list(Path.of(args[0]))) {
            for(var p:files.filter(f->f.toString().endsWith(".json")).sorted().toList()) {
                var r=parser.readTree(p.toFile());
                var pages=new ArrayList<Passage>();
                String raw=null;
                for(var e:r.get("trace")) {
                    if(e.has("evidence")) for(var ref:e.get("evidence")) {
                        var c=new Citation(UUID.randomUUID(),0,ref.asText(),1);
                        pages.add(new Passage(c,""));
                    }
                    if(e.has("draft")) raw=e.get("draft").asText();
                }
                if(raw==null || pages.size()!=17)throw new IllegalStateException();
                PolicyAnswers.Answer a;
                try {
                    a=PolicyWriter.parse(raw,pages,"km".equals(r.get("lang").asText()));
                } catch(IllegalArgumentException bad) {
                    if(args.length==1) throw bad;
                    System.out.println("Blocked "+r.get("id"));
                    blocked++;
                    continue;
                }
                if(a.text().isBlank())throw new IllegalStateException();
                System.out.println("Parsed "+r.get("id")+" with "+a.citations().size()+" references");
                count++;
            }
        }
        System.out.printf("Accepted %d, blocked %d%n",count,blocked);
        if(args.length==1 && count!=10)throw new IllegalStateException("Expected ten new captures");
        if(args.length>1 && count+blocked!=102)throw new IllegalStateException("Expected full practice set");
    }
}
