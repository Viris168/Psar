package com.psar.ai.service.rag;

import com.psar.ai.service.rag.Retriever.Citation;
import org.junit.jupiter.api.Test;
import java.util.*;

import static org.assertj.core.api.Assertions.*;

class PolicyEvaluationTest {
    static double recall(PolicyCases.Case sample, List<Citation> result) {
        if (sample.pages().isEmpty()) throw new IllegalArgumentException("Score abstention separately");
        return result.stream().limit(5).filter(r->sample.file().equals(r.title()))
                .map(Citation::page).distinct().filter(sample.pages()::contains).count()/(double)sample.pages().size();
    }

    @Test void frozenCorpusHasSeparateLanguageAndAbstentionGroups() {
        var queries=PolicyCases.cases();
        assertThat(queries).extracting(PolicyCases.Case::question).doesNotHaveDuplicates();
        for (String lang:List.of("en","km")) {
            var cases=queries.stream().filter(c->c.language().equals(lang)).toList();
            assertThat(cases.stream().filter(c->c.pages().isEmpty())).hasSize(20);
            assertThat(cases.stream().filter(c->!c.pages().isEmpty())).hasSize(50);
        }
        assertThat(queries.stream().filter(c->c.language().equals("mixed"))).hasSize(10);
    }

    @Test void repeatedPagesWrongDocumentsAndLowRanksCannotIncreaseRecall() {
        var q=PolicyCases.cases().get(2);
        var id=UUID.randomUUID();
        var rule=new Citation(id,0,q.file(),1);
        var condition=new Citation(id,1,q.file(),2);
        var wrong=new Citation(UUID.randomUUID(),1,"wrong",2);
        assertThat(recall(q,List.of(rule,rule,wrong,rule,rule,condition))).isEqualTo(.5);
        assertThat(recall(q,List.of(rule,condition))).isOne();
    }
}
