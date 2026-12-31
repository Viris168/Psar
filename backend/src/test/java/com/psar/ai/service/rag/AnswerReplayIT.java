package com.psar.ai.service.rag;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.psar.ai.config.AiProperties;
import com.psar.ai.service.chat.ConversationService.Turn;
import com.psar.ai.service.memory.ChatMemory;
import com.psar.ai.service.rag.Retriever.*;
import com.psar.ai.service.tool.Actor;
import com.psar.catalog.dto.response.CategoryTreeResponse;
import java.util.*;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Re-execute local selection only. Never reuse a provider answer or treat a deferred call as success. */
class AnswerReplayIT {
    static class RequiresProvider extends RuntimeException {}
    @Test void replayCapturedRetrieval() throws Exception {
        var mapper=new ObjectMapper();
        var actor=new Actor(1,Actor.Role.ADMIN);
        var ai=mock(AiProperties.class);
        when(ai.maxContextTokens()).thenReturn(8192);
        when(ai.maxOutputTokens()).thenReturn(1024);
        var tree=FreshPolicies.HOLDOUT.stream().map(i->new CategoryTreeResponse(
                i.code(),i.en(),i.km(),null,List.of())).toList();
        try (var out=Files.newBufferedWriter(Path.of("target/answer-replay.csv"))) {
            out.write("dataset,language,question,expected_pages,local_path,cited_pages,required_pages_complete\n");
            for (String dataset:List.of("fresh","policy")) {
                var pending=new HashSet<>(dataset.equals("fresh")?FreshPolicies.questions(FreshPolicies.HOLDOUT):PolicyCases.cases());
                for (String line:Files.readAllLines(Path.of("target/"+dataset+"-retrieval.jsonl"))) {
                    var row=mapper.readTree(line);
                    var q=mapper.treeToValue(row.get("case"),PolicyCases.Case.class);
                    assertThat(pending.remove(q)).isTrue();
                    var lookup=new HashMap<Citation,Passage>();
                    for (var h:mapper.treeToValue(row.get("candidates"),HybridRetriever.Hit[].class))
                        lookup.put(h.passage().source(),h.passage());
                    var selected=Arrays.stream(mapper.treeToValue(row.get("retrieved"),Citation[].class))
                            .map(c->Objects.requireNonNull(lookup.get(c))).toList();
                    var search=mock(HybridRetriever.class);
                    when(search.search(actor,q.question())).thenReturn(selected);
                    when(search.scope(q.question())).thenReturn(PolicyVocabulary.match(q.question(),
                            PolicyText.terms(q.question()),dataset.equals("fresh")?tree:List.of()));
                    for (var page:selected) when(search.passage(page.source())).thenReturn(Optional.of(page));
                    var answers=new PolicyAnswers(search,mapper,null,ai);
                    var turn=new Turn(actor,UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),1,
                            ChatMemory.prepare(q.question(),q.language().equals("km")?"km":"en",8192));
                    String path,coverage="",pages="";
                    try {
                        var result=answers.answer(turn,q.question(),(messages,delta)->{throw new RequiresProvider();});
                        var refs=result.citations();
                        path=refs.isEmpty()?"abstain":"extractive";
                        pages=String.join(" ",refs.stream().map(c->c.title()+"#"+c.page()).toList());
                        for (var ref:refs) assertThat(result.text()).contains(lookup.get(ref).text());
                        if (q.pages().isEmpty()) assertThat(refs).isEmpty();
                        else {
                            coverage=String.valueOf(PolicyEvaluationTest.recall(q,refs)==1
                                    && refs.stream().allMatch(c->c.title().equals(q.file())));
                            assertThat(coverage).as(q.question()).isEqualTo("true");
                        }
                    } catch (RequiresProvider deferred) { path="needs_provider"; }
                    out.write(dataset+","+q.language()+",\""+q.question().replace("\"","\"\"")+"\","+q.pages().size()+","+path+","+pages+","+coverage+"\n");
                }
                assertThat(pending).isEmpty();
            }
        }
    }
}
