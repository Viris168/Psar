package com.psar.ai.service.rag;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.psar.ai.config.AiProperties;
import com.psar.ai.service.chat.ConversationService.Turn;
import com.psar.ai.service.memory.ChatMemory;
import com.psar.ai.service.rag.Retriever.Citation;
import com.psar.ai.service.rag.Retriever.Passage;
import com.psar.ai.service.tool.Actor;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/**
 * Replays the original questions and public passages without changing the archived run.
 * Candidate delivery is controlled: this tests routing, selection validation, evidence
 * completion and arithmetic, not live database retrieval or model quality.
 * Mixed order questions use the private-free projected topics verified in the authenticated controller tests.
 */
class HistoricalFailureReplayTest {
    private static final Path FIXTURE = Path.of("..", "task", "evidence",
            "phase11-live-acceptance", "20261230T051937Z", "bilingual-questions.json");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @ParameterizedTest(name = "historical {0}")
    @ValueSource(strings = {"EN06", "EN07", "EN15", "KM02", "KM06", "KM07", "KM09", "KM15"})
    void replay(String id) throws Exception {
        var fixture = MAPPER.readTree(FIXTURE.toFile());
        JsonNode question = null;
        for (var q : fixture.get("questions")) {
            if (id.equals(q.get("id").asText())) question = q;
        }
        assertThat(question).as(id).isNotNull();
        var q = question.get("question").asText();
        var lang = question.get("lang").asText();
        var required = new ArrayList<String>();
        question.get("requiredPages").forEach(p -> required.add(p.asText()));
        String file = required.getFirst().split("#")[0];
        var candidates = new ArrayList<Passage>();
        for (var doc : fixture.get("documents")) {
            if (!file.equals(doc.get("file").asText())) continue;
            assertThat(doc.get("audience").asText()).isEqualTo("PUBLIC");
            var document = UUID.nameUUIDFromBytes(file.getBytes(StandardCharsets.UTF_8));
            int index = 0;
            for (var page : doc.get("pages"))
                candidates.add(new Passage(new Citation(document, index, file, ++index), page.asText()));
        }
        assertThat(candidates).isNotEmpty();
        var aliases = new ArrayList<PolicyVocabulary.Alias>();
        for (var product : fixture.get("products"))
            aliases.add(new PolicyVocabulary.Alias(product.get("sku").asText(),
                    product.get("name").asText(), product.get("nameKh").asText()));
        var actor = new Actor(11, Actor.Role.CUSTOMER);
        var turn = new Turn(actor, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                1, new ChatMemory.Input("", q, 80, lang));
        var settings = mock(AiProperties.class);
        when(settings.maxContextTokens()).thenReturn(8192);
        when(settings.maxOutputTokens()).thenReturn(4096);
        var retriever = mock(HybridRetriever.class);
        var answers = new PolicyAnswers(retriever, MAPPER, null, settings);
        // The authenticated ChatControllerTest separately asserts the exact
        // projection from these original mixed questions and owned order context.
        var routed = switch (id) {
            case "EN15" -> "warranty policy coverage and exceptions and claim paperwork RK934 RiverKite Max";
            case "KM15" -> "គោលការណ៍បង្វិលទំនិញ និងករណីលើកលែង how many days and replaced keyboard RK934 RiverKite Max";
            default -> answers.query(turn);
        };
        assertThat(routed).isNotBlank();
        when(retriever.search(actor, routed)).thenReturn(candidates);
        when(retriever.scope(routed)).thenReturn(PolicyVocabulary.match(routed,
                PolicyText.terms(routed), List.of(), aliases));
        candidates.forEach(p -> when(retriever.passage(p.source())).thenReturn(Optional.of(p)));
        // Simulate a selector returning only the first required page. Additional
        // requested facets must be validated/completed by application logic.
        String selection = required.getFirst().split("#")[1];
        var answer = answers.answer(turn, routed, (messages, delta) -> delta.accept(selection));
        assertThat(answer.citations()).isNotEmpty().doesNotHaveDuplicates();
        assertThat(answer.citations().stream().map(c -> file + "#" + c.page()).toList())
                .containsAll(required);
        for (var citation : answer.citations()) {
            assertThat(candidates.stream().map(Passage::source).toList()).contains(citation);
            var passage = candidates.stream().filter(p -> p.source().equals(citation)).findFirst().orElseThrow();
            assertThat(answer.text()).contains(passage.text());
        }
        switch (id) {
            case "EN06" -> assertThat(answer.text()).contains("13 days", "equals", "on time under the stated inclusive limit", "charger", "etched lid");
            case "EN07" -> assertThat(answer.text()).contains("19 days", "17 days", "exceeds", "2 days");
            case "EN15" -> assertThat(answer.text()).contains("23 months", "display faults", "bent hinges", "original digital invoice");
            case "KM15" -> assertThat(answer.text()).contains("16 days", "replaced keyboard");
            case "KM02" -> assertThat(answer.text()).contains("one free cable repair per purchase");
            case "KM06" -> assertThat(answer.text()).contains("12 ថ្ងៃ", "17 ថ្ងៃ", "តិចជាង");
            case "KM07" -> assertThat(answer.text()).contains("19 ថ្ងៃ", "16 ថ្ងៃ", "លើស", "3 ថ្ងៃ");
            case "KM09" -> assertThat(answer.text()).contains("13 days", "charger", "etched lid");
            default -> throw new AssertionError(id);
        }
    }
}
