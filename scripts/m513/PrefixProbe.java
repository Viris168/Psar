package com.psar.ai.service.memory;

import com.psar.ai.service.chat.ConversationService.Turn;
import com.psar.ai.service.tool.Actor;
import org.springframework.ai.chat.messages.Message;
import java.util.*;
import java.io.*;

public class PrefixProbe {
    public static void main(String[] args) {
        var rows=new BufferedReader(new InputStreamReader(System.in)).lines().toList();
        if(rows.size()!=12) throw new IllegalArgumentException("Expected 12 turns");
        var memory=new MemoryManager(null,null,null,null,"product-search-v2");
        var chat=UUID.randomUUID();
        for(boolean stable:List.of(false,true)) {
            var history=new ArrayList<ChatMemory.Pair>();
            List<Message> prior=List.of();
            var counts=new ArrayList<Integer>();
            for(String row:rows) {
                var p=row.split("\\t");
                var input=ChatMemory.prepare(p[0],"en",8192);
                var turn=new Turn(new Actor(1,Actor.Role.CUSTOMER),chat,UUID.randomUUID(),UUID.randomUUID(),1,input);
                var rule=stable || SessionState.laptop(p[0]) ? memory.instructions(turn) : "";
                var prompt=ContextBuilder.build(input,rule,"Optional state "+counts.size(),history);
                int n=0;
                while(n<Math.min(prompt.size(),prior.size()) && prompt.get(n).getMessageType()==prior.get(n).getMessageType()
                      && prompt.get(n).getText().equals(prior.get(n).getText())) n++;
                if(!prior.isEmpty()) counts.add(n);
                prior=prompt;
                history.addFirst(new ChatMemory.Pair(p[0],p[1]));
                if(history.size()>6) history.removeLast();
            }
            System.out.println((stable?"Stable":"Historical conditional")+" shared messages="+counts);
        }
    }
}
