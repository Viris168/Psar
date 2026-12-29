package com.psar.ai.service.rag;

import com.psar.ai.service.rag.HybridRetriever.Hit;
import com.psar.ai.service.rag.Retriever.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PolicyVocabularyTest {
    private final UUID id=UUID.randomUUID();
    private final Passage rule=new Passage(new Citation(id,0,"General",1),"Printers (MP-82) may be returned unopened.");
    private final Passage pickup=new Passage(new Citation(id,1,"General",2),"Our courier arranges pickup.");

    private List<Passage> rank(String query, double score) {
        var terms=PolicyText.terms(query);
        return HybridRetriever.rank(List.of(new Hit(rule,score,false)),terms,
                PolicyVocabulary.match(query,terms),.65,false);
    }

    @ParameterizedTest
    @ValueSource(strings={"Can I return a printer?", "តើខ្ញុំអាចបង្វិលម៉ាស៊ីនបោះពុម្ពវិញបានទេ?",
            "Return terms for MP-82"})
    void corroboratedTermsCanRecoverLowSimilarity(String query) {
        assertThat(rank(query,.31)).containsExactly(rule);
    }

    @ParameterizedTest
    @ValueSource(strings={"Printer warranty", "Tell me about printers", "Returns for MP-820",
            "How do I return a fridge?", "តើខ្ញុំអាចបង្វិលកៅអីបានទេ?", "Return fees for printers"})
    void weakOrUnrelatedEvidenceCannotOverrideTheFloor(String query) {
        assertThat(rank(query,.31)).isEmpty();
    }

    @Test void requireBothTopicsAcrossPages() {
        String q="Which courier handles printer returns?";
        var scope=PolicyVocabulary.match(q,PolicyText.terms(q));
        assertThat(scope.coversRequest(List.of(rule))).isFalse();
        assertThat(scope.coversRequest(List.of(rule,pickup))).isTrue();
    }

    @Test void khmerAddsLexicalAliasesWithoutChangingTheQuestion() {
        String q="គោលការណ៍បង្វិលស្បែកជើង";
        var terms=PolicyText.terms(q);
        var scope=PolicyVocabulary.match(q,terms);
        assertThat(scope.expand(terms)).contains("shoes","returns");
        assertThat(terms).doesNotContain("shoes");
    }

    @Test void compoundEvidenceCannotCrossVersionsOrSkipAChunk() {
        String query="Which courier handles printer returns?";
        var scope=PolicyVocabulary.match(query,PolicyText.terms(query));
        var wrongVersion=new Passage(new Citation(UUID.randomUUID(),1,"General",2),pickup.text());
        var unrelated=new Passage(new Citation(id,4,"General",5),pickup.text());
        assertThat(scope.evidence(List.of(rule,wrongVersion,unrelated))).isEmpty();
        assertThat(scope.evidence(List.of(pickup,rule))).containsExactly(rule,pickup);
    }

    @Test void uncataloguedTradeNameRequiresExactTokenAndPolicyTopic() {
        String q="តើ SteamPro ធានាប៉ុន្មានខែ?";
        var match=PolicyVocabulary.match(q,PolicyText.terms(q));
        assertThat(match.supports("SteamPro warranty excludes scale.")).isTrue();
        assertThat(match.supports("SteamProMax warranty excludes scale.")).isFalse();
        assertThat(match.supports("SteamPro exchange requirements")).isFalse();
        assertThat(match.supports("Other warranty policy")).isFalse();
        for (String text:List.of("Warranty term?", "WarrAnty duration?", "What is the warranty?"))
            assertThat(PolicyVocabulary.match(text,PolicyText.terms(text)).scoped()).isFalse();
    }

    @Test void tradeNameCanEndASentenceButNotAnIdentifier() {
        String query="I use SwitchBrook. What is the exchange deadline?";
        var scope=PolicyVocabulary.match(query,PolicyText.terms(query));
        assertThat(scope.scoped()).isTrue();
        assertThat(scope.supports("SwitchBrook exchange within 4 days.")).isTrue();
        assertThat(scope.supports("SwitchBrook.Max exchange within 4 days.")).isFalse();
        for (String q:List.of("SwitchBrook.Max exchange", "SwitchBrook-Pro exchange"))
            assertThat(PolicyVocabulary.match(q,PolicyText.terms(q)).scoped()).isFalse();
    }

    @Test void catalogUsesLiteralPublicNamesAndBothLanguages() {
        var label=new com.psar.catalog.dto.response.CategoryTreeResponse(
                "audio","Audio (Pro)","ឧបករណ៍សំឡេង",null,List.of());
        String query="តើឧបករណ៍សំឡេងមានធានាទេ?";
        var scope=PolicyVocabulary.match(query,PolicyText.terms(query),List.of(label));
        assertThat(scope.scoped()).isTrue();
        assertThat(scope.supports("Audio (Pro) warranty information")).isTrue();
        assertThat(scope.supports("Audio warranty information")).isFalse();
        assertThat(PolicyVocabulary.match(query,PolicyText.terms(query),List.of()).scoped()).isFalse();
        assertThat(PolicyAnswers.isPolicyQuestion("What is the exchange rate?")).isFalse();
    }
}
