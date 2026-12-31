package com.psar.ai.service.rag;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.psar.ai.config.AiProperties;
import com.psar.ai.service.chat.ChatProvider;
import com.psar.ai.service.chat.ConversationService.Turn;
import com.psar.ai.service.memory.ChatMemory;
import com.psar.ai.service.rag.Retriever.Citation;
import com.psar.ai.service.rag.Retriever.Passage;
import com.psar.ai.service.tool.Actor;
import com.psar.common.exception.NotFoundException;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class M320EvidenceTest {
    private final UUID id=UUID.randomUUID();
    private final Actor actor=new Actor(5,Actor.Role.CUSTOMER);
    private Passage page(int i,String text) {
        return new Passage(new Citation(id,i,"Terms",i+1),text);
    }
    private PolicyVocabulary.Match scope(String query) {
        return PolicyVocabulary.match(query,PolicyText.terms(query));
    }
    private List<Passage> complete(String q,List<Passage> pages,List<Passage> chosen) {
        return PolicyEvidence.complete(q,pages,chosen,scope(q));
    }

    @Test void imperativeRequirementAndExclusionMustBothBePresent() {
        var rule=page(0,"AZ71 return requests are due within 9 days from receipt.");
        var condition=page(1,"Return AZ71 with its pouch. A cut seal rules out a return.");
        String q="សុំដឹងលក្ខខណ្ឌបង្វិល AZ71 ទាំងពេលកំណត់ គ្រឿងត្រូវភ្ជាប់ និងករណីលើកលែង។";
        assertThat(complete(q,List.of(condition,rule),List.of(rule))).containsExactly(rule,condition);
        var onlyRequirement=page(1,"Return AZ71 with its pouch.");
        assertThat(complete(q,List.of(rule,onlyRequirement),List.of(rule))).isEmpty();
        var onlyExclusion=page(1,"AZ71 return excludes a cut seal.");
        assertThat(complete(q,List.of(rule,onlyExclusion),List.of(rule))).isEmpty();
        assertThat(PolicyEvidence.heading(true,List.of(rule,condition))).contains("9 ថ្ងៃ គិតចាប់ពីថ្ងៃទទួលទំនិញ [1]");
    }

    @Test void warrantyCompoundRequiresActualPaperworkNotJustCoverageAndExclusions() {
        var coverage=page(0,"AZ71 warranty runs for 15 months from purchase. It covers cables but excludes clips.");
        var proof=page(1,"For AZ71 warranty claims, present the original invoice. A screenshot is insufficient.");
        String q="AZ71 warranty coverage, exceptions and claim paperwork";
        assertThat(complete(q,List.of(coverage,proof),List.of(coverage))).containsExactly(coverage,proof);
        assertThat(complete(q,List.of(coverage),List.of(coverage))).isEmpty();
        var other=page(1,"For BY99 warranty claims, present the original invoice.");
        assertThat(complete(q,List.of(coverage,other),List.of(coverage))).isEmpty();
        var distant=new Passage(new Citation(UUID.randomUUID(),1,"Other",2),proof.text());
        assertThat(complete(q,List.of(coverage,distant),List.of(coverage))).isEmpty();
    }

    @Test void narrowProofSelectionDoesNotAddUnrequestedCoverage() {
        var coverage=page(0,"AZ71 warranty covers cables but excludes clips.");
        var proof=page(1,"For AZ71 warranty claims, present the original invoice.");
        assertThat(complete("AZ71 warranty invoice?",List.of(coverage,proof),List.of(proof))).containsExactly(proof);
        assertThat(complete("AZ71 return invoice?",List.of(page(2,"AZ71 return within 7 days from receipt.")),
                List.of(page(2,"AZ71 return within 7 days from receipt.")))).isEmpty();
    }

    @Test void repairCountAndDurationSummaryAreCitedAndDoNotOverrideExclusion() {
        var repair=page(0,"AZ71 warranty provides two free cable repairs per purchase.");
        assertThat(PolicyEvidence.heading(true,List.of(repair))).contains("2 ដង ក្នុងមួយការទិញ [1]");
        var negated=page(0,"AZ71 warranty does not provide two free cable repairs.");
        assertThat(PolicyEvidence.heading(true,List.of(negated))).doesNotContain("2 ដង");
        var exception=page(1,"AZ71 returns are accepted within 16 days from receipt, except items with a replaced keyboard.");
        assertThat(PolicyEvidence.heading(true,List.of(repair,exception)))
                .contains("មិនអាចបង្វិលទំនិញដែលបានប្ដូរក្ដារចុចរួចទេ [2]","16 ថ្ងៃ គិតចាប់ពីថ្ងៃទទួលទំនិញ");
    }

    @Test void aCitationMustStillResolveToTheExactQuotedContent() {
        var rule=page(0,"AZ71 return within 9 days from receipt.");
        String q="AZ71 return how many days?";
        var turn=new Turn(actor,id,id,id,1,new ChatMemory.Input("",q,80,"en"));
        var ai=mock(AiProperties.class);
        when(ai.maxContextTokens()).thenReturn(8192);
        when(ai.maxOutputTokens()).thenReturn(8192);
        var search=mock(HybridRetriever.class);
        when(search.search(actor,q)).thenReturn(List.of(rule));
        when(search.scope(q)).thenReturn(scope(q));
        when(search.passage(rule.source())).thenReturn(Optional.of(rule),Optional.of(new Passage(rule.source(),"Updated.")));
        var provider=mock(ChatProvider.class);
        var answers=new PolicyAnswers(search,new ObjectMapper(),null,ai);
        assertThatThrownBy(()->answers.answer(turn,q,provider)).isInstanceOf(NotFoundException.class);
        verifyNoInteractions(provider);
    }

    @Test void selectionRejectsNonCandidateAndDuplicateCitationIdentity() {
        var rule=page(0,"AZ71 return within 9 days.");
        var invented=page(1,"AZ71 return requires a case.");
        var changed=new Passage(rule.source(),"AZ71 return requires a case.");
        String q="AZ71 return policy";
        assertThat(complete(q,List.of(rule),List.of(invented))).isEmpty();
        assertThat(complete(q,List.of(rule,changed),List.of(rule,changed))).isEmpty();
    }
}
