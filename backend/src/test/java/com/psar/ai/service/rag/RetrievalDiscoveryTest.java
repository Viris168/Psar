package com.psar.ai.service.rag;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.psar.ai.config.AiProperties;
import com.psar.ai.service.chat.ConversationService.Turn;
import com.psar.ai.service.memory.ChatMemory;
import com.psar.ai.service.rag.Retriever.*;
import com.psar.ai.service.tool.Actor;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class RetrievalDiscoveryTest {
    private final UUID id=UUID.randomUUID();
    private final Actor actor=new Actor(2,Actor.Role.CUSTOMER);
    private final HybridRetriever search=mock(HybridRetriever.class);
    private final AiProperties ai=mock(AiProperties.class);
    private final PolicyAnswers service=new PolicyAnswers(search,new ObjectMapper(),null,ai);

    private Turn turn(String text) {
        return new Turn(actor,id,id,id,1,new ChatMemory.Input("",text,30,"km"));
    }

    @Test void noKeywordStillSearchesAndEmptyResultsFallBack() {
        for (String text:List.of("តើអាចផ្ញើទៅហាងបានទេ?", "How is this made?")) {
            assertThat(service.discover(turn(text))).isNull();
            verify(search).search(actor,text);
        }
    }

    @Test void discoveryReusesPassagesAndPreservesOriginalQuestion() {
        String q="ប្រគល់ AZ-81 វិញបានទេ?";
        var turn=turn(q);
        var page=new Passage(new Citation(id,0,"Terms",1),"AZ-81 returns are accepted.");
        when(search.search(actor,q)).thenReturn(List.of(page));
        when(search.passage(page.source())).thenReturn(Optional.of(page));
        when(ai.maxContextTokens()).thenReturn(8192);
        when(ai.maxOutputTokens()).thenReturn(1024);
        var discovery=service.discover(turn);
        var answer=service.answerDiscovered(turn,discovery,(messages,delta)->{
            assertThat(messages.getLast().getText()).startsWith(q);
            delta.accept("1");
        });
        assertThat(answer.citations()).containsExactly(page.source());
        verify(search,times(1)).search(actor,q);
    }

    @Test void replacedScreenIsAConditionAndNotASecondProduct() {
        String q="ខ្ញុំបានប្ដូរអេក្រង់រួច។ តើអាចប្រគល់ Az-81 វិញបានទេ?";
        var terms=PolicyText.terms(q);
        var scope=PolicyVocabulary.match(q,terms);
        assertThat(scope.englishSearch(q)).contains("Az-81","return","replaced screen");
        var page=new Passage(new Citation(id,0,"Terms",1),"Az-81 returns exclude units with a replaced screen.");
        var hit=new HybridRetriever.Hit(page,0.536,true);
        assertThat(HybridRetriever.rank(List.of(hit),terms,scope,0.65,true)).containsExactly(page);
        var unrelated=new Passage(page.source(),"Az-81 exchange requires a box.");
        assertThat(HybridRetriever.rank(List.of(new HybridRetriever.Hit(unrelated,0.536,true)),
                terms,scope,0.65,true)).isEmpty();
    }

    @Test void redactsPrivateFieldsBeforeDiscovery() {
        service.discover(turn("Where is order #123456"));
        verify(search).search(actor,"Where is");
    }
}
