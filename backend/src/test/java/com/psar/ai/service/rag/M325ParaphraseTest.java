package com.psar.ai.service.rag;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.psar.ai.config.AiProperties;
import com.psar.ai.service.chat.ConversationService.Turn;
import com.psar.ai.service.memory.ChatMemory;
import com.psar.ai.service.rag.Retriever.Citation;
import com.psar.ai.service.rag.Retriever.Passage;
import com.psar.ai.service.tool.Actor;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.util.*;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class M325ParaphraseTest {
    record Scenario(String id, String en, String km, List<String> pages, List<Integer> required,
                    List<String> english, List<String> khmer) {}
    private static final ObjectMapper MAPPER = new ObjectMapper();

    static Stream<Object[]> cases() throws IOException {
        try (var data = M325ParaphraseTest.class.getResourceAsStream("/rag/m325.json")) {
            var cases = MAPPER.readValue(data, Scenario[].class);
            assertThat(cases).hasSize(15);
            return Arrays.stream(cases).flatMap(s -> Stream.of("en","km").map(lang -> new Object[]{s.id,lang,s}));
        }
    }

    @ParameterizedTest(name="{0} {1}")
    @MethodSource("cases")
    void paraphrase(String id,String lang,Scenario scenario) {
        boolean km = lang.equals("km");
        String question = km ? scenario.km : scenario.en;
        UUID doc = new UUID(325,1);
        var actor = new Actor(9,Actor.Role.CUSTOMER);
        var turn = new Turn(actor,doc,doc,doc,1,new ChatMemory.Input("",question,80,lang));
        var search = mock(HybridRetriever.class);
        var settings = mock(AiProperties.class);
        when(settings.maxContextTokens()).thenReturn(8192);
        when(settings.maxOutputTokens()).thenReturn(1024);
        var answers = new PolicyAnswers(search,MAPPER,null,settings);
        String query = answers.query(turn);
        assertThat(query).as("policy route").isNotBlank();
        var terms = PolicyText.terms(query);
        var scope = PolicyVocabulary.match(query,terms,List.of(),
                List.of(new PolicyVocabulary.Alias("BT396","PineLoom","តម្បាញស្រល់")));
        var pages = new ArrayList<Passage>();
        // Supply a high-scoring unrelated product and weak lexical hits. No database or embedding calls.
        var hits = new ArrayList<HybridRetriever.Hit>();
        var other = new Passage(new Citation(new UUID(325,2),0,"Other",1),
                "ZA802 warranty covers clips. ZA802 returns within 95 days.");
        hits.add(new HybridRetriever.Hit(other,.92,false));
        for (String text : scenario.pages) {
            int i=pages.size();
            var page = new Passage(new Citation(doc,i,"Terms",i+1),text);
            pages.add(page);
            hits.add(new HybridRetriever.Hit(page,.35,true));
        }
        var ranked = HybridRetriever.rank(hits,terms,scope,.65,true);
        when(search.search(actor,query)).thenReturn(ranked);
        when(search.scope(query)).thenReturn(scope);
        for (var page : ranked) when(search.passage(page.source())).thenReturn(Optional.of(page));
        // A deliberately incomplete selector never sees the expectations.
        var answer = answers.answer(turn,query,(messages,delta)->delta.accept("1"));
        var expected = scenario.required.stream().map(n -> pages.get(n-1)).toList();
        assertThat(ranked).as("ranked evidence").containsAll(expected);
        assertThat(answer.citations()).as("source set").containsExactlyInAnyOrderElementsOf(
                expected.stream().map(Passage::source).toList());
        if (expected.isEmpty()) {
            assertThat(answer).isEqualTo(PolicyAnswers.unsupported(turn));
            return;
        }
        for (var page : expected)
            assertThat(answer.text()).contains("["+(answer.citations().indexOf(page.source())+1)+"] "+page.text());
        if (km) {
            // Verify the explanations as rendered, excluding verbatim source excerpts.
            String summary = answer.text().split("\\n\\n\\[1\\] ",2)[0];
            for (var page : expected) {
                int citation = answer.citations().indexOf(page.source())+1;
                assertThat(summary.lines().anyMatch(line -> line.contains("["+citation+"]")
                        && line.matches(".*[ក-អ].*"))).as("Khmer citation %s",citation).isTrue();
            }
            switch (id) {
                case "labels" -> assertThat(summary).contains("ស្រោមសម្រាប់ធ្វើដំណើរ","ខ្សែរ៉ូតរហែកមិនអាចប្ដូរ");
                case "split" -> assertThat(summary).contains("ឧបករណ៍ចាប់សញ្ញាសើមមិនអាចប្ដូរ","កាតក្រិតតម្រូវ");
                case "bullets" -> assertThat(summary).contains("គម្របកែវថត និងក្រណាត់","កញ្ចក់ឆ្កូតមិនអាចប្ដូរ");
                case "proof" -> assertThat(summary).contains("វិក្កយបត្រឌីជីថលច្បាប់ដើម","ច្បាប់ថតចម្លងតែមួយមុខមិនគ្រប់គ្រាន់ទេ");
                case "three-pages" -> assertThat(summary).contains("22 ថ្ងៃ","ជើងភ្ជាប់ឧបករណ៍","បាត់ស្លាកលេខស៊េរីមិនអាចបង្វិល");
            }
        }
        var conclusions = km ? scenario.khmer : scenario.english;
        if (conclusions!=null) assertThat(answer.text()).contains(conclusions.toArray(String[]::new));
    }
}
