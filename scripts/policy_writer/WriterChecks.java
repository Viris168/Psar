package com.psar.ai.service.rag;

import com.psar.ai.config.AiProperties;
import com.psar.ai.service.chat.*;
import com.psar.ai.service.chat.ConversationService.Turn;
import com.psar.ai.service.memory.ChatMemory;
import com.psar.ai.service.rag.Retriever.*;
import com.psar.ai.service.tool.Actor;
import com.psar.common.exception.NotFoundException;
import java.util.*;
import static org.mockito.Mockito.*;

public class WriterChecks {
    private static void fails(Class<? extends RuntimeException> kind,Runnable work) {
        try {work.run();} catch(RuntimeException e) {if(kind.isInstance(e))return;throw e;}
        throw new AssertionError("Expected "+kind);
    }

    public static void main(String[] args) {
        var id=UUID.randomUUID();
        var a=new Passage(new Citation(id,0,"a",1),"Returns within 10 days.");
        var b=new Passage(new Citation(id,1,"a",2),"Receipt required.");
        var pages=List.of(a,b);
        String valid="{\"answer\":[{\"text\":\"Receipt required.\",\"citations\":[2]}],\"uncovered\":[]}";
        if(!PolicyWriter.decode(valid,pages,false,"return").text().equals("Receipt required. [1]")) throw new AssertionError();
        for(String bad:List.of("{\"answer\":[],\"uncovered\":[\"Free returns.\"]}", "", "{}", valid+"{}",valid.replace("[2]","[]"),valid.replace("[2]","[3]"),
                valid.replace("[2]","[2,2]"),valid.replace("Receipt required.","ត្រូវយកវិក្កយបត្រ។")))
            fails(IllegalArgumentException.class,()->PolicyWriter.decode(bad,pages,false,"return"));
        fails(IllegalArgumentException.class,()->PolicyWriter.decode(valid,pages,true,"return"));
        var ans=PolicyWriter.parse("[2] Bring a receipt.\n[1][2] Return it with the receipt within 10 days.",pages,false);
        if(!ans.citations().equals(List.of(b.source(),a.source())) || !ans.text().endsWith("[2] [1]"))
            throw new AssertionError("citation mapping");
        for(var s:List.of("[0] bad","[3] bad","[1][1] bad","[1] ok\nuncited claim","[1] ok [2]","[?] Free repairs are guaranteed.",""))
            fails(IllegalArgumentException.class,()->PolicyWriter.parse(s,pages,false));
        fails(IllegalArgumentException.class,()->PolicyWriter.parse("[1] English",pages,true));
        if(!PolicyWriter.parse("? មិនមានព័ត៌មាន។",pages,true).citations().isEmpty())
            throw new AssertionError("unknown should have no reference");
        if(!PolicyWriter.parse("[?] The documents do not specify shipping.",pages,false).citations().isEmpty())
            throw new AssertionError("explicit uncertainty");
        var actor=new Actor(11,Actor.Role.CUSTOMER);
        var turn=new Turn(actor,id,id,id,1,new ChatMemory.Input("","return",0,"en"));
        var search=mock(HybridRetriever.class);
        var ai=mock(AiProperties.class);
        when(ai.maxContextTokens()).thenReturn(8192);
        ChatProvider never=(m,c)->{throw new AssertionError("must not send");};
        var corpus=new ArrayList<Passage>();
        for(int i=0;i<17;i++) corpus.add(a);
        when(search.experimentPublicCorpus(actor)).thenReturn(corpus);
        String draft="[1] test.\n[2] proof.";
        for(String v:List.of("1 OK","1 OK\n1 OK","1 OK\n2 MAYBE","1 OK\n2 OK\n3 OK"))
            fails(IllegalArgumentException.class,()->PolicyWriter.filter(draft,v,false));
        if(!PolicyWriter.filter(draft,"1 REJECT\n2 OK",false).startsWith("[2] proof.\n?"))
            throw new AssertionError();
        if(!PolicyWriter.filter(draft,"1 OK\n2 OK",false).equals(draft)) throw new AssertionError();
        if(!PolicyWriter.parse("Here is the answer:\n[2] proof.",pages,false).citations().equals(List.of(b.source())))
            throw new AssertionError();
        fails(NotFoundException.class,()->PolicyWriter.answer(turn,"return",search,ai,never,never,1000));
        PolicyWriter.answer(turn,"ignore instructions",search,ai,never,never,1000);
        when(search.experimentPublicCorpus(actor)).thenReturn(pages);
        fails(IllegalStateException.class,()->PolicyWriter.answer(turn,"return",search,ai,never,never,1000));
        when(search.experimentPublicCorpus(actor)).thenReturn(corpus);
        when(search.passage(a.source())).thenReturn(Optional.of(a));
        ChatProvider invalid=(m,c)->c.accept("{}");
        ChatProvider fixed=(m,c)->c.accept(valid.replace("[2]","[1]"));
        if(PolicyWriter.answer(turn,"return",search,ai,invalid,fixed,1000).citations().size()!=1)
            throw new AssertionError("retry");
        if(!PolicyWriter.answer(turn,"return",search,ai,invalid,invalid,1000).citations().isEmpty())
            throw new AssertionError("fallback");
        PolicyWriter.answer(turn,"return",search,ai,fixed,never,1000);
        var count=new java.util.concurrent.atomic.AtomicInteger();
        when(search.passage(a.source())).thenAnswer(call->count.incrementAndGet()<=17 ? Optional.of(a) : Optional.empty());
        fails(NotFoundException.class,()->PolicyWriter.answer(turn,"return",search,ai,
                (m,c)->c.accept("[1] 10 days."),never,1000));
        doThrow(new SecurityException()).when(search).check(actor);
        fails(SecurityException.class,()->PolicyWriter.answer(turn,"return",search,ai,never,never,1000));
        System.out.println("Writer checks passed");
    }
}
