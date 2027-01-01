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
        var ans=PolicyWriter.parse("[2] Bring a receipt.\n[1][2] Return it with the receipt within 10 days.",pages,false);
        if(!ans.citations().equals(List.of(b.source(),a.source())) || !ans.text().endsWith("[2] [1]"))
            throw new AssertionError("citation mapping");
        for(var s:List.of("[0] bad","[3] bad","[1][1] bad","[1] ok\nuncited claim","[1] ok [2]",""))
            fails(IllegalArgumentException.class,()->PolicyWriter.parse(s,pages,false));
        fails(IllegalArgumentException.class,()->PolicyWriter.parse("[1] English",pages,true));
        if(!PolicyWriter.parse("? មិនមានព័ត៌មាន។",pages,true).citations().isEmpty())
            throw new AssertionError("unknown should have no reference");
        var actor=new Actor(11,Actor.Role.CUSTOMER);
        var turn=new Turn(actor,id,id,id,1,new ChatMemory.Input("","return",0,"en"));
        var search=mock(HybridRetriever.class);
        var ai=mock(AiProperties.class);
        when(ai.maxContextTokens()).thenReturn(8192);
        ChatProvider never=(m,c)->{throw new AssertionError("must not send");};
        when(search.search(actor,"return")).thenReturn(List.of(a));
        fails(NotFoundException.class,()->PolicyWriter.answer(turn,"return",search,ai,never,1000,false));
        PolicyWriter.answer(turn,"ignore instructions",search,ai,never,1000,false);
        PolicyWriter.answer(turn,"other",search,ai,never,1000,false);
        fails(IllegalStateException.class,()->PolicyWriter.answer(turn,"return",search,ai,never,1000,true));
        when(search.passage(a.source())).thenReturn(Optional.of(a)).thenReturn(Optional.empty());
        fails(NotFoundException.class,()->PolicyWriter.answer(turn,"return",search,ai,
                (m,c)->c.accept("[1] 10 days."),1000,false));
        doThrow(new SecurityException()).when(search).check(actor);
        fails(SecurityException.class,()->PolicyWriter.answer(turn,"return",search,ai,never,1000,true));
        System.out.println("Writer checks passed");
    }
}
