package com.psar.ai.service.rag;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.psar.ai.config.AiProperties;
import com.psar.ai.service.chat.ConversationService.Turn;
import com.psar.ai.service.memory.ChatMemory;
import com.psar.ai.service.rag.Retriever.Citation;
import com.psar.ai.service.rag.Retriever.Passage;
import com.psar.ai.service.tool.Actor;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Path;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/** Replay saved public citations and search topics. No DB, embeddings or remote selector. */
class KhmerEvidenceReplayTest {
    private static final Path RUN = Path.of("../task/evidence/phase11-live-acceptance/20261230T090900Z");

    @ParameterizedTest(name = "{0} Khmer explanation preserves original sources")
    @ValueSource(strings={"KM01","KM03","KM04","KM05","KM08","KM09","KM10","KM15"})
    void localizedEvidence(String id) throws Exception {
        var mapper = new ObjectMapper();
        var fixture = mapper.readTree(RUN.resolve("bilingual-questions.json").toFile());
        var saved = mapper.readTree(RUN.resolve("turns/"+id+".json").toFile());
        var aliases = new ArrayList<PolicyVocabulary.Alias>();
        for (var product : fixture.get("products"))
            aliases.add(new PolicyVocabulary.Alias(product.get("sku").asText(),product.get("name").asText(),
                    product.get("nameKh").asText()));
        var pages = new ArrayList<Passage>();
        for (var ref : saved.get("citations")) {
            var citation = mapper.treeToValue(ref,Citation.class);
            for (var doc : fixture.get("documents")) {
                if (!citation.title().equals(doc.get("file").asText())) continue;
                assertThat(doc.get("audience").asText()).isEqualTo("PUBLIC");
                pages.add(new Passage(citation,doc.get("pages").get(citation.page()-1).asText()));
            }
        }
        assertThat(pages).isNotEmpty().hasSize(saved.get("citations").size());
        var query = saved.get("trace").findValue("search").asText();
        var actor = new Actor(11,Actor.Role.CUSTOMER);
        var conversation = UUID.randomUUID();
        var turn = new Turn(actor,conversation,conversation,conversation,1,
                new ChatMemory.Input("",saved.get("question").asText(),80,"km"));
        var ai = mock(AiProperties.class);
        when(ai.maxContextTokens()).thenReturn(8192);
        when(ai.maxOutputTokens()).thenReturn(1024);
        var search = mock(HybridRetriever.class);
        when(search.search(actor,query)).thenReturn(pages);
        when(search.scope(query)).thenReturn(PolicyVocabulary.match(query,PolicyText.terms(query),List.of(),aliases));
        for (var page : pages) when(search.passage(page.source())).thenReturn(Optional.of(page));
        var answer = new PolicyAnswers(search,mapper,null,ai).answer(turn,query,
                (messages,delta)->delta.accept(pages.size()==2?"1,2":"1"));
        assertThat(answer.citations()).containsExactlyElementsOf(pages.stream().map(Passage::source).toList());
        for (int i=0;i<pages.size();i++)
            assertThat(answer.text()).contains("["+(i+1)+"] "+pages.get(i).text());
        String summary=answer.text().split("\n\n\\[1\\] ")[0];
        assertThat(summary).contains("[1]");
        if (pages.size()==2) assertThat(summary).contains("[2]");
        switch(id) {
            case "KM01" -> assertThat(summary).contains("ឥណទាន","8 ថ្ងៃធ្វើការ");
            case "KM03" -> assertThat(summary).contains("15 ខែ","ថ្ងៃទិញ");
            case "KM04" -> assertThat(summary).contains("ខាងត្បូង","ថ្ងៃសុក្រ");
            case "KM05" -> assertThat(summary).contains("តម្រងដើម","ធុងទឹក");
            case "KM08" -> assertThat(summary).contains("14 ថ្ងៃ","អាដាប់ទ័រ","លាបពណ៌");
            case "KM09" -> assertThat(summary).contains("កុងតាក់","ជើងទម្រ","គម្របអំពូល","ឌុយភ្លើង");
            case "KM10" -> assertThat(summary).contains("វិក្កយបត្រ","បង្កាន់ដៃបង់ប្រាក់តាមកាត");
            case "KM15" -> assertThat(summary).contains("ប្ដូរថ្ម","18 ថ្ងៃ","ថ្ងៃទទួលទំនិញ");
            default -> throw new AssertionError(id);
        }
    }
}
