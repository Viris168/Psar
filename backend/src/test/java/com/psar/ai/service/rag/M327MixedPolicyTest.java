package com.psar.ai.service.rag;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.psar.ai.config.AiProperties;
import com.psar.ai.service.chat.ChatProvider;
import com.psar.ai.service.chat.ConversationService.Turn;
import com.psar.ai.service.chat.TurnBudget;
import com.psar.ai.service.memory.ChatMemory;
import com.psar.ai.service.rag.Retriever.Citation;
import com.psar.ai.service.rag.Retriever.Passage;
import com.psar.ai.service.tool.Actor;
import com.psar.ai.service.tool.StoreTools.OrderFact;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class M327MixedPolicyTest {
    // Complement the controller's shortened policy stub with the full KM15 source and default output cap.
    @Test void km15DeliveryAndCompleteCitedPolicyFitTogetherWithoutInference() {
        var actor = new Actor(7, Actor.Role.CUSTOMER);
        var id = UUID.randomUUID();
        var fact = new OrderFact("ORD-000001", "DELIVERED", LocalDate.of(2026,12,24),
                Optional.of("SW925 SilkWing Pro"));
        String query = "គោលការណ៍បង្វិលទំនិញ និងករណីលើកលែង how many days and replaced display "
                + fact.publicProduct().orElseThrow();
        var turn = new Turn(actor, id, id, id, 1, new ChatMemory.Input("", query, 80, "km"));
        var source = new Passage(new Citation(id, 3, "pro.pdf", 4),
                "SW925 returns are accepted within 24 days from receipt, except units with a replaced screen.");
        var ai = mock(AiProperties.class);
        when(ai.maxContextTokens()).thenReturn(8192);
        when(ai.maxOutputTokens()).thenReturn(1024);
        var search = mock(HybridRetriever.class);
        when(search.search(actor, query)).thenReturn(List.of(source));
        when(search.scope(query)).thenReturn(PolicyVocabulary.match(query, PolicyText.terms(query)));
        when(search.passage(source.source())).thenReturn(Optional.of(source));
        var provider = mock(ChatProvider.class);

        var policy = new PolicyAnswers(search, new ObjectMapper(), null, ai).answer(turn, query, provider);
        String mixed = fact.summary(true) + "\n\n" + policy.text();
        assertThat(mixed).contains("បានដឹកជញ្ជូនដល់គោលដៅនៅថ្ងៃទី ២៤ ខែធ្នូ ឆ្នាំ២០២៦",
                "24 ថ្ងៃ គិតចាប់ពីថ្ងៃទទួលទំនិញ", "មិនអាចបង្វិលទំនិញដែលបានប្ដូរអេក្រង់រួចទេ [1]",
                "[1] " + source.text());
        assertThat(policy.citations()).containsExactly(source.source());
        assertThat(TurnBudget.tokens(mixed)).isLessThanOrEqualTo(ai.maxOutputTokens());
        verifyNoInteractions(provider);
    }
}
