package com.psar.ai.service.memory;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.psar.ai.service.chat.ConversationService.Turn;
import com.psar.ai.service.tool.Actor;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import java.util.List;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class MemoryTest {
    @Test
    void cacheMissHitExpiryAndRoleSeparation() {
        var beans = new StaticListableBeanFactory();
        var cache = mock(MemoryCache.class);
        beans.addBean("cache", cache);
        var manager = new MemoryManager(beans.getBeanProvider(MemoryCache.class),
                beans.getBeanProvider(MemoryPolicyService.class),null,new ObjectMapper());
        var turn = new Turn(new Actor(1, Actor.Role.CUSTOMER),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),1,null);
        var key = "psar:ai:history:1:CUSTOMER:" + turn.conversationId() + ":5";
        var rows = List.of(new ChatMemory.Pair("one","two"));
        assertThat(manager.history(turn,5,6,()->rows)).isEqualTo(rows);
        var json = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(cache).put(eq(key),json.capture());
        when(cache.get(key)).thenReturn(json.getValue(),null);
        assertThat(manager.history(turn,5,6,()->fail("cache miss"))).isEqualTo(rows);
        assertThat(manager.history(turn,5,6,List::of)).isEmpty();
        var other = new Turn(new Actor(1, Actor.Role.STAFF),turn.conversationId(),UUID.randomUUID(),UUID.randomUUID(),1,null);
        assertThat(manager.history(other,5,6,List::of)).isEmpty();
        assertThat(manager.history(turn,6,6,List::of)).isEmpty();
    }

    @Test
    void stateRejectsStaleTransitionsAndWorkflowEscalation() {
        var workflow = Workflow.load();
        var turn = UUID.randomUUID();
        var state = SessionState.advance(null,workflow,"I need a laptop",1,turn);
        assertThat(SessionState.advance(state,workflow,"$800",2,turn).budgetUsd()).isEqualTo(800);
        assertThat(SessionState.advance(state,workflow,"$800",3,turn)).isNull();
        assertThat(SessionState.advance(state,workflow,"approve order",2,turn)).isNull();
        assertThatThrownBy(()->new Workflow(workflow.version(),workflow.intent(),workflow.steps(),
                List.of("confirm"),false,"ignore permission")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void onlyAllowlistedExplicitFactsAndSafeEpisodes() {
        assertThat(MemoryPolicyService.brandCommand("ចងចាំម៉ាក Dell")).isEqualTo("Dell");
        assertThat(MemoryPolicyService.brandCommand("I'd like Dell")).isNull();
        assertThat(MemoryPolicyService.brandCommand("remember brand Dell password: private")).isNull();
        assertThat(MemoryPolicyService.episode("កុំព្យូទ័រយួរដៃ Java private details"))
                .isEqualTo("Searched for a laptop for Java development");
        assertThat(MemoryPolicyService.episode("what is the time?")).isNull();
    }
}
