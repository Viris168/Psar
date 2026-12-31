package com.psar.ai.service.rag;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.psar.ai.config.AiProperties;
import com.psar.ai.service.chat.ConversationService.Turn;
import com.psar.ai.service.memory.ChatMemory;
import com.psar.ai.service.rag.Retriever.Citation;
import com.psar.ai.service.rag.Retriever.Passage;
import com.psar.ai.service.tool.Actor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.MethodSource;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class M328KhmerEvidenceTest {
    record Case(String id, String query, List<String> pages, List<String> refs, String expected) {
        public String toString() { return id; }
    }
    record Fixture(List<PolicyVocabulary.Alias> aliases, Map<String,String> sources, List<Case> cases) {}
    static final ObjectMapper JSON = new ObjectMapper();
    static Fixture fixture() throws Exception {
        try (var in = M328KhmerEvidenceTest.class.getResourceAsStream("/m328-km.json")) {
            return JSON.readValue(in, Fixture.class);
        }
    }
    static List<Case> cases() throws Exception { return fixture().cases(); }
    static Passage page(String key, String text) {
        String file = key.split("#")[0];
        int n = Integer.parseInt(key.split("#")[1]);
        return new Passage(new Citation(UUID.nameUUIDFromBytes(file.getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                n-1,file,n),text);
    }

    // Frozen policy inputs and retrieval order from 20261230T100620Z. KM15 starts after the owned-order projection.
    @ParameterizedTest @MethodSource("cases")
    void replay(Case test) throws Exception {
        var data = fixture();
        var actor = new Actor(7, Actor.Role.CUSTOMER);
        var id = UUID.randomUUID();
        String q = test.query();
        var turn = new Turn(actor,id,id,id,1,new ChatMemory.Input("",q,80,"km"));
        var ai = mock(AiProperties.class);
        when(ai.maxContextTokens()).thenReturn(8192);
        when(ai.maxOutputTokens()).thenReturn(1024);
        var search = mock(HybridRetriever.class);
        var pages = test.pages().stream().map(key -> page(key,data.sources().get(key))).toList();
        when(search.search(actor,q)).thenReturn(pages);
        when(search.scope(q)).thenReturn(PolicyVocabulary.match(q,PolicyText.terms(q),List.of(),data.aliases()));
        for (var p : pages) when(search.passage(p.source())).thenReturn(Optional.of(p));
        var answer = new PolicyAnswers(search,JSON,null,ai).answer(turn,q,(messages,delta) -> {
            assertThat(test.id()).isNotIn("KM04","KM06","KM07");
            delta.accept(switch (test.id()) {
                case "KM03" -> "1,2";
                case "KM08" -> "1,2,3";
                case "KM10" -> "3";
                default -> "1";
            });
        });
        assertThat(answer.text()).contains(test.expected());
        assertThat(answer.citations()).extracting(c -> c.title()+"#"+c.page()).containsExactlyElementsOf(test.refs());
        for (var key : test.refs()) assertThat(answer.text()).contains(data.sources().get(key));
        if (test.id().equals("KM06")) assertThat(answer.text()).contains("នៅសល់ 3 ថ្ងៃ","ឆ្នាំងសាកមកជាមួយ [2]","បាត់ស្លាកលេខស៊េរីមិនអាចបង្វិលវិញបានទេ [3]");
        if (test.id().equals("KM07")) assertThat(answer.text()).contains("ហួសកំណត់ 2 ថ្ងៃ");
    }

    private static final String REQUEST = "ក្នុងមួយការទិញ តើការធានា PX57 រ៉ាប់រងការជួសជុលខ្សែដោយឥតគិតថ្លៃប៉ុន្មានដង?";
    private static final String GRANT = "PX57 warranty covers four free cable repairs per purchase.";
    private static final Passage LIMIT = page("terms#1","PX57 returns within 5 days from receipt.");

    @Test void publicAliasAndHistoricalEnglishQuestionUseOnlyTheMatchingModel() throws Exception {
        var data=fixture();
        var grant=page("amber.pdf#2",data.sources().get("amber.pdf#2"));
        var other=page("other.pdf#1","PX58 warranty provides seven free cable repairs per purchase.");
        for (String q : List.of(data.cases().get(3).query(),
                "How many free cable repairs does the AR456 warranty grant for a single purchase?")) {
            var scope=PolicyVocabulary.match(q,PolicyText.terms(q),List.of(),data.aliases());
            assertThat(PolicyEvidence.supportedCableCount(q,List.of(grant,other),scope)).isTrue();
            assertThat(PolicyEvidence.supportedCableCount(q,List.of(other),scope)).isFalse();
            assertThat(PolicyEvidence.completeLookup(q,List.of(grant,other),scope)).containsExactly(grant);
        }
    }

    @Test void alternativeCableRepairGrantAndInsuranceAreDistinct() {
        var p = page("terms#2",GRANT);
        for (String q : List.of(REQUEST,"How many free cable repairs does PX57 warranty cover per purchase?")) {
            var scope = PolicyVocabulary.match(q, PolicyText.terms(q));
            assertThat(PolicyEvidence.supportedCableCount(q,List.of(p),scope)).isTrue();
            var other=page("other#1",GRANT.replace("PX57","PX58"));
            assertThat(PolicyEvidence.supportedCableCount(q,List.of(p,other),scope)).isTrue();
            assertThat(PolicyEvidence.completeLookup(q,List.of(p,other),scope)).containsExactly(p);
            assertThat(PolicyEvidence.supportedCableCount(q,List.of(p,page("terms#3",GRANT.replace("four","six"))),scope)).isFalse();
        }
        assertThat(PolicyEvidence.heading(true,List.of(p))).contains("4 ដង ក្នុងមួយការទិញ [1]");
        assertThat(PolicyEvidence.missingRequestedFact(REQUEST+" និងធានារ៉ាប់រង?",List.of(p))).isTrue();
    }

    @ParameterizedTest @ValueSource(strings={
            "PX57 warranty covers four free cable repairs.",
            "PX57 warranty covers free cable repairs per purchase.",
            "PX57 warranty covers four free switch repairs per purchase.",
            "PX57 warranty covers four free cable repairs per year.",
            "PX57 warranty lasts for four months.",
            "PX57 warranty does not cover four free cable repairs per purchase.",
            "PX58 warranty covers four free cable repairs per purchase."
    })
    void rejectUnsupportedGrant(String text) {
        var scope = PolicyVocabulary.match(REQUEST,PolicyText.terms(REQUEST));
        assertThat(PolicyEvidence.supportedCableCount(REQUEST,List.of(page("terms#1",text)),scope)).isFalse();
    }

    @Test void elapsedWithNoSpacesAndExactLeapDayBoundary() {
        String elapsed = "ទទួលបាន PX57 កាលពី៣ថ្ងៃមុន តើនៅសល់ប៉ុន្មានថ្ងៃ?";
        assertThat(PolicyDeadline.compare(elapsed,List.of(LIMIT),true)).get().asString().contains("នៅសល់ 2 ថ្ងៃ","5 ថ្ងៃ [1]");
        String dates = "ទទួលបាន PX57 ថ្ងៃទី២០២៤-០២-២៩ ស្នើបង្វិលទំនិញថ្ងៃទី២០២៤-០៣-០៥";
        assertThat(PolicyDeadline.compare(dates,List.of(LIMIT),true)).get().asString()
                .contains("5 ថ្ងៃ ស្មើនឹងកំណត់ 5 ថ្ងៃ [1]","នៅទាន់ពេល");
        assertThat(PolicyDeadline.compare("Received PX57 on 2024-02-29. Return on 2024-03-05?",List.of(LIMIT),false))
                .get().asString().contains("5 days equals the stated limit of 5 days [1]","timing only");
        assertThat(PolicyDeadline.compare(elapsed,List.of(LIMIT,page("terms#2","Returns within 6 days from receipt.")),true)).isEmpty();
        assertThat(PolicyDeadline.compare(elapsed,List.of(page("terms#2","Returns within 6 days from dispatch.")),true)).isEmpty();
    }

    @ParameterizedTest @ValueSource(strings={
            "ទទួលបាន PX57 ថ្ងៃទី២០២៣-០២-២៩ ស្នើបង្វិលទំនិញថ្ងៃទី២០២៣-០៣-០៥",
            "ទទួលបាន PX57 ថ្ងៃទី២០២៤-០៣-១៩ ស្នើបង្វិលទំនិញថ្ងៃទី២០២៤-០៣-០៥",
            "បានទិញ PX57 កាលពី ៨ ថ្ងៃមុន ហើយទទួលបានថ្ងៃនេះ",
            "ទទួលបាន PX57 កាលពី ៣ ថ្ងៃមុន ឬ ៤ ថ្ងៃមុន",
            "ទទួលបាន PX57 ថ្ងៃទី២០២៤-០២-២៩ បន្ទាប់ពីទិញ ស្នើបង្វិលទំនិញថ្ងៃទី២០២៤-០៣-០៥"
    })
    void neverGuessAnInterval(String query) {
        assertThat(PolicyDeadline.compare(query,List.of(LIMIT),true)).isEmpty();
    }
}
