package com.psar.ai.service.rag;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.psar.ai.config.AiProperties;
import com.psar.ai.service.chat.ConversationService.Turn;
import com.psar.ai.service.memory.ChatMemory;
import com.psar.ai.service.rag.Retriever.*;
import com.psar.ai.service.tool.Actor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class PolicySelectionTest {
    @Test void componentNamesRespectCompoundsAndNumber() {
        assertThat(KhmerPolicySummary.subjects("ខ្សែរ៉ូតរហែក")).hasSize(1).allMatch(p->p.matcher("a torn zip").find());
        assertThat(KhmerPolicySummary.subjects("ខ្សែ")).hasSize(1).allMatch(p->p.matcher("cable repairs").find());
    }
    private final UUID id=UUID.randomUUID();
    private final Actor actor=new Actor(1,Actor.Role.CUSTOMER);
    private final HybridRetriever search=mock(HybridRetriever.class);
    private final AiProperties ai=mock(AiProperties.class);
    private final PolicyAnswers answers=new PolicyAnswers(search,new ObjectMapper(),null,ai);
    private final AtomicInteger calls=new AtomicInteger();

    private PolicyAnswers.Answer ask(String lang,String q,String rule,String... responses) {
        when(ai.maxContextTokens()).thenReturn(8192);
        when(ai.maxOutputTokens()).thenReturn(1024);
        var turn=new Turn(actor,id,id,id,1,new ChatMemory.Input("",q,60,lang));
        var page=new Passage(new Citation(id,0,"Terms",1),rule);
        when(search.search(actor,q)).thenReturn(List.of(page));
        when(search.scope(q)).thenReturn(PolicyVocabulary.match(q,PolicyText.terms(q)));
        when(search.passage(page.source())).thenReturn(Optional.of(page));
        calls.set(0);
        return answers.answer(turn,q,(messages,out)->{
            int n=calls.getAndIncrement();
            if(n==1) assertThat(messages.getFirst().getText()).contains("1 through 1");
            String reply=responses[n];
            if(!reply.isEmpty()) out.accept(reply);
        });
    }

    @ParameterizedTest @ValueSource(strings={"","  ","9","0","1,1","[2]","1 plus text","2\n1"})
    void invalidSelectionRetriesOnce(String bad) {
        assertThat(ask("en","Exchange policy?","Exchange at any branch.",bad,"1").citations()).hasSize(1);
        assertThat(calls).hasValue(2);
    }

    @Test void repeatedMalformedRepliesFailClosedInBothLanguages() {
        for(String lang:List.of("en","km")) {
            var reply=ask(lang,"Exchange policy?","Exchange at any branch.","9".repeat(5000),"");
            assertThat(calls).hasValue(2);
            assertThat(reply.citations()).isEmpty();
            assertThat(reply.text()).startsWith(lang.equals("km")?"ខ្ញុំ":"I could not");
        }
        assertThat(ask("en","Exchange policy?","Exchange at any branch.","NONE").citations()).isEmpty();
        assertThat(calls).hasValue(1);
    }

    @Test void topicalButUnsupportedAnswersAndProposedValues() {
        String terms="ZT90 warranty lasts 16 months from purchase.";
        assertThat(ask("en","Is the ZT90 warranty transferable?",terms,"1").citations()).isEmpty();
        assertThat(ask("km","អាចផ្ទេរការធានា ZT90 បានទេ?",terms,"1").citations()).isEmpty();
        assertThat(ask("en","Is the ZT90 warranty two years?",terms,"NONE").text()).contains("16 months");
        String repairs="ZT90 warranty repairs take place at the west counter on Fridays.";
        assertThat(ask("en","Are ZT90 warranty repairs at the east counter on Monday?",repairs,"NONE")
                .text()).contains("west counter on Fridays");
        assertThat(ask("en","What time does the ZT90 warranty desk open?",repairs,"1").citations()).isEmpty();
    }

    @Test void distinguishWeekdayFromDurationAndPartsFromDepartments() {
        String schedule="ET31 warranty repairs take place at the service counter on Mondays.";
        assertThat(ask("en","On what day can I get ET31 warranty repairs?",schedule,"1").citations()).hasSize(1);
        assertThat(ask("en","How many days do ET31 warranty repairs take?",schedule,"1").citations()).isEmpty();
        assertThat(ask("km","ប្ដូរ ET31 ត្រូវយកផ្នែកអ្វីខ្លះ?",
                "ET31 exchanges require the original adapter.","1").citations()).hasSize(1);
    }

    @Test void explicitItemRequirementsSurviveAnUnrelatedNeighbor() {
        String rule="ZX77 exchanges require the original cable and case.";
        var item=new Passage(new Citation(id,0,"Rules",1),rule);
        var refund=new Passage(new Citation(id,1,"Rules",2),"ZX77 refunds require a receipt.");
        for(String q:List.of("What parts must I bring for a ZX77 exchange?",
                "តើត្រូវយកអ្វីមកប្ដូរ ZX77?")) {
            assertThat(PolicyFocus.correction(q,List.of(refund,item),scope(q))).containsExactly(item);
            assertThat(PolicyFocus.correction(q,List.of(refund),scope(q))).isEmpty();
        }
    }

    @Test void exchangeQuestionsRequireTheNamedConditionOrAccessory() {
        var proof=new Passage(new Citation(id,0,"Rules",1),"For a ZX77 exchange, bring a receipt.");
        var damage=new Passage(new Citation(id,1,"Rules",2),"A painted casing disqualifies the ZX77 exchange.");
        var contents=new Passage(new Citation(id,2,"Rules",3),"ZX77 exchanges require a charger and a battery.");
        String q="Can I get a ZX77 exchange with a painted casing?";
        assertThat(PolicyFocus.correction(q,List.of(proof,damage),scope(q))).containsExactly(damage);
        assertThat(PolicyFocus.answers(q,List.of(proof))).isFalse();
        String km="ពេលប្ដូរ ZX77 តើអាចទុកឆ្នាំងសាកនៅផ្ទះទេ?";
        assertThat(PolicyFocus.correction(km,List.of(proof,contents),scope(km))).containsExactly(contents);
    }

    @Test void distinguishPaymentAndFeesAndRequireDocumentaryEvidence() {
        String payment="ខ្ញុំបានទូទាត់ថ្លៃ ZX99 ដោយកាតឥណពន្ធ។ តើហាងសងប្រាក់វិញទេ?";
        String refund="ZX99 refunds go back to the original debit card.";
        assertThat(scope(payment).supports(refund)).isTrue();
        assertThat(scope(payment+" ចុះថ្លៃសេវា?").supports(refund)).isFalse();
        assertThat(scope("បង់ថ្លៃដឹកជញ្ជូន ZX99 សងប្រាក់").supports(refund)).isFalse();
        assertThat(scope("You charged my card for ZX99. Refund?").supports(refund)).isTrue();
        String q="Which document must I submit for a ZX99 exchange?";
        assertThat(ask("en",q,"For a ZX99 exchange, submit the inspection card.","NONE").citations()).hasSize(1);
        assertThat(ask("en",q,"For a ZX99 exchange, present your credit card.","1").citations()).isEmpty();
        assertThat(ask("en",q,"A wet sensor rules out a ZX99 exchange.","1").citations()).isEmpty();
    }

    @Test void anAllowanceIsNotAPrice() {
        var count=new Passage(new Citation(id,0,"Rules",1),"ZX99 covers two free visits.");
        var fee=new Passage(new Citation(id,1,"Rules",2),"Additional visits cost $12 each.");
        for (var q:List.of("How much does an additional visit cost?", "ចុះទៅម្ដងទៀតតម្លៃប៉ុន្មាន?")) {
            assertThat(PolicyFocus.answers(q,List.of(count))).isFalse();
            assertThat(PolicyFocus.answers(q,List.of(fee))).isTrue();
        }
    }

    private static PolicyVocabulary.Match scope(String q) {
        return PolicyVocabulary.match(q,PolicyText.terms(q));
    }
}
