package com.psar.ai.service.rag;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.psar.ai.config.AiProperties;
import com.psar.ai.service.chat.ChatProvider;
import com.psar.ai.service.chat.ConversationService.Turn;
import com.psar.ai.service.memory.ChatMemory;
import com.psar.ai.service.rag.Retriever.Citation;
import com.psar.ai.service.rag.Retriever.Passage;
import com.psar.ai.service.tool.Actor;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class M323EvidenceTest {
    private final UUID doc = UUID.randomUUID();
    private static final String QUESTION = "What are the QJ82 exchange requirements and exceptions?";
    private final Passage requirement = page(0, "For a QJ82 exchange, bring the original pouch.");
    private final Passage exclusion = page(1, "A torn strap disqualifies a QJ82 exchange.");

    private Passage page(int index, String text) {
        return new Passage(new Citation(doc, index, "Exchange", index + 1), text);
    }

    private PolicyVocabulary.Match scope(String query) {
        return PolicyVocabulary.match(query, PolicyText.terms(query));
    }

    private PolicyAnswers.Answer answer(String query, List<Passage> pages, ChatProvider provider) {
        var actor = new Actor(7, Actor.Role.CUSTOMER);
        var turn = new Turn(actor, doc, doc, doc, 1, new ChatMemory.Input("", query, 80, "en"));
        var ai = mock(AiProperties.class);
        when(ai.maxContextTokens()).thenReturn(8192);
        when(ai.maxOutputTokens()).thenReturn(1024);
        var search = mock(HybridRetriever.class);
        when(search.search(actor, query)).thenReturn(pages);
        when(search.scope(query)).thenReturn(scope(query));
        for (var page : pages) when(search.passage(page.source())).thenReturn(Optional.of(page));
        return new PolicyAnswers(search, new ObjectMapper(), null, ai).answer(turn, query, provider);
    }

    @Test void historicalEn09AcceptsCompleteSinglePageWithoutProviderOrDuration() {
        String query = "Explain the PL326 exchange requirements and exceptions together.";
        var source = new Passage(new Citation(doc, 1, "palm.pdf", 2),
                "For a PalmLoop PL326 exchange, bring both ear pads. A snapped frame rules out an exchange.");
        var provider = mock(ChatProvider.class);
        var answer = answer(query, List.of(source), provider);
        assertThat(answer.citations()).containsExactly(source.source());
        assertThat(answer.text()).contains("[1] " + source.text());
        verifyNoInteractions(provider);
    }

    @Test void adjacentRequirementsAndExclusionsCompletePartialSelectionInSourceOrder() {
        var pages = List.of(exclusion, requirement);
        assertThat(PolicyEvidence.complete(QUESTION, pages, List.of(exclusion), scope(QUESTION)))
                .containsExactly(requirement, exclusion);
        var provider = mock(ChatProvider.class);
        var answer = answer(QUESTION, pages, provider);
        assertThat(answer.citations()).containsExactly(requirement.source(), exclusion.source());
        assertThat(answer.text()).contains("[1] " + requirement.text(), "[2] " + exclusion.text());
        verifyNoInteractions(provider);
    }

    @Test void selectorCannotSubstituteOneFacetForBoth() {
        for (var partial : List.of(requirement, exclusion,
                page(0, "QJ82 exchanges are allowed within 14 days except damaged items."))) {
            var result = answer(QUESTION, List.of(partial), (messages, delta) -> delta.accept("1"));
            assertThat(result.citations()).isEmpty();
            assertThat(result.text()).contains("could not verify");
        }
    }

    @Test void adjacentEvidenceMustShareProductTopicAndDocument() {
        for (var other : List.of(page(1, "A torn strap rules out a ZA67 exchange."),
                page(1, "A torn strap rules out a QJ82 refund."),
                new Passage(new Citation(UUID.randomUUID(), 1, "Other", 2), exclusion.text()))) {
            var candidates = List.of(requirement, other);
            assertThat(PolicyEvidence.complete(QUESTION, candidates, List.of(requirement), scope(QUESTION))).isEmpty();
            assertThat(PolicyEvidence.complete(QUESTION, candidates, candidates, scope(QUESTION))).isEmpty();
        }
    }

    @Test void explicitDeadlineOrBaseRuleStillNeedsSupport() {
        var pair = List.of(requirement, exclusion);
        for (String query : List.of("QJ82 exchange deadline, requirements and exceptions",
                "QJ82 exchange rules, requirements and exceptions", "QJ82 exchange policy including exceptions")) {
            assertThat(PolicyEvidence.complete(query, pair, pair, scope(query))).isEmpty();
            var deadline = page(2, "QJ82 exchange requests are allowed within 8 days from receipt.");
            var all = List.of(requirement, exclusion, deadline);
            assertThat(PolicyEvidence.complete(query, all, pair, scope(query))).containsExactlyElementsOf(all);
        }
    }
}
