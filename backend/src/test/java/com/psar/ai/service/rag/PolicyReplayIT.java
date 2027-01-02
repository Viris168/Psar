package com.psar.ai.service.rag;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.psar.ai.config.AiProperties;
import com.psar.ai.service.rag.HybridRetriever.Hit;
import com.psar.ai.service.rag.Retriever.*;
import com.psar.ai.service.tool.Actor;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.*;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/** Explicit offline regression run. Replay captured candidates, never fabricate embedding scores. */
class PolicyReplayIT {

    @Test void compareCapturedRanks() throws Exception {
        var input=Path.of(System.getProperty("policy.capture","target/policy-retrieval.jsonl"));
        var mapper=new ObjectMapper();
        var actor=new Actor(1,Actor.Role.ADMIN);
        var ai=mock(AiProperties.class);
        when(ai.enabled()).thenReturn(true);
        var pending=new HashSet<>(PolicyCases.cases());
        var scores=new TreeMap<String,double[]>();
        try (var out=Files.newBufferedWriter(Path.of("target/policy-replay.csv"))) {
            out.write("language,question,baseline_recall,replayed_recall,candidate_pages\n");
            for (String line:Files.readAllLines(input)) {
                var row=mapper.readTree(line);
                var q=mapper.treeToValue(row.get("case"),PolicyCases.Case.class);
                assertThat(pending.remove(q)).as(q.question()).isTrue();
                var hits=Arrays.asList(mapper.treeToValue(row.get("candidates"),Hit[].class));
                var before=Arrays.asList(mapper.treeToValue(row.get("retrieved"),Citation[].class));
                var search=new HybridRetriever(null,i->actor,null,ai,mock(com.psar.catalog.service.CategoryService.class)) {
                    @Override List<Hit> candidates(Actor who,String query,List<String> terms,String english) { return hits; }
                    @Override Optional<Passage> read(UUID id,int index) {
                        return hits.stream().map(Hit::passage).filter(p->p.source().documentId().equals(id)
                                && p.source().chunkIndex()==index).findFirst();
                    }
                };
                ReflectionTestUtils.setField(search,"minEn",0.65);
                ReflectionTestUtils.setField(search,"minKm",0.65);
                var after=search.search(actor,q.question()).stream().map(Passage::source).toList();
                var stats=scores.computeIfAbsent(q.language(),k->new double[7]);
                String a="",b="";
                if (q.pages().isEmpty()) {
                    stats[3]++;
                    if (!before.isEmpty()) stats[4]++;
                    if (!after.isEmpty()) stats[5]++;
                } else {
                    stats[0]++;
                    double oldRecall=PolicyEvaluationTest.recall(q,before);
                    double newRecall=PolicyEvaluationTest.recall(q,after);
                    stats[1]+=oldRecall;
                    stats[2]+=newRecall;
                    if (newRecall==1) stats[6]++;
                    a=Double.toString(oldRecall);
                    b=Double.toString(newRecall);
                }
                var pages=after.stream().map(c->c.title()+"#"+c.page()).toList();
                out.write(q.language()+",\""+q.question().replace("\"","\"\"")+"\","+a+","+b+","+String.join(" ",pages)+"\n");
            }
        }
        assertThat(pending).isEmpty();
        scores.forEach((lang,s)->System.out.printf(Locale.ROOT,
                "Replay %s old=%.2f new=%.2f complete=%.0f/%.0f unsupported with hits before=%.0f after=%.0f out of %.0f%n",
                lang,s[1]/s[0],s[2]/s[0],s[6],s[0],s[4],s[5],s[3]));
        scores.forEach((lang,s)->{
            if (!lang.equals("mixed")) assertThat(s[2]/s[0]).as(lang).isGreaterThanOrEqualTo(.95);
            assertThat(s[5]).isLessThanOrEqualTo(s[4]);
        });
    }
}
