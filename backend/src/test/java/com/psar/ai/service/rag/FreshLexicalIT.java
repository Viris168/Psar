package com.psar.ai.service.rag;

import com.psar.ai.service.rag.Retriever.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/** Standalone PostgreSQL diagnostic. No model, embeddings, Gemini or fabricated similarity values. */
class FreshLexicalIT {
    private static String quote(String text) { return "'"+text.replace("'","''")+"'"; }

    private static String postgres(Path dir, String sql) throws Exception {
        String bin=System.getProperty("pg.bin","/usr/lib/postgresql/16/bin");
        var db=dir.resolve("db");
        var in=Files.writeString(dir.resolve("in.sql"),sql);
        var out=dir.resolve("out.txt");
        if (!Files.exists(db)) {
            int status=new ProcessBuilder(bin+"/initdb","-D",db.toString(),"--locale=C.UTF-8")
                    .redirectErrorStream(true).redirectOutput(out.toFile()).start().waitFor();
            if (status!=0) throw new IOException(Files.readString(out));
        }
        int status=new ProcessBuilder(bin+"/postgres","--single","-D",db.toString(),"postgres")
                .redirectInput(in.toFile()).redirectErrorStream(true).redirectOutput(out.toFile()).start().waitFor();
        String result=Files.readString(out);
        if (status!=0 || result.contains("ERROR:") || result.contains("FATAL:")) throw new IOException(result);
        return result;
    }

    @Test void measure(@TempDir Path dir) throws Exception {
        boolean dev=Boolean.getBoolean("policy.dev");
        var items=dev?FreshPolicies.DEV:FreshPolicies.HOLDOUT;
        var questions=FreshPolicies.questions(items);
        var catalog=items.stream().map(i->new com.psar.catalog.dto.response.CategoryTreeResponse(
                i.code(),i.en(),i.km(),null,List.of())).toList();
        var old=new HashSet<>(PolicyCases.cases().stream().map(PolicyCases.Case::question).toList());
        var pages=new LinkedHashMap<Integer,Passage>();
        var setup=new StringBuilder("create table eligible(id int,chunk_index int,terms tsvector,identifiers text[]);\n");
        for (var item:items) {
            UUID id=UUID.nameUUIDFromBytes(item.name().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            var chunks=PolicyText.parse(PolicyTest.pdf(item.rule(),item.exception()));
            assertThat(chunks).hasSize(2);
            for (var chunk:chunks) {
                int key=pages.size();
                pages.put(key,new Passage(new Citation(id,chunk.page()-1,item.name(),chunk.page()),chunk.input()));
                var terms=PolicyText.terms(item.name()+" "+chunk.input());
                setup.append("insert into eligible values(").append(key).append(",").append(chunk.page()-1)
                        .append(",to_tsvector('simple',").append(quote(String.join(" ",terms)))
                        .append("),string_to_array(").append(quote(String.join(",",PolicyText.codes(terms)))).append(",','));\n");
            }
        }
        String lexical=HybridRetriever.SEARCH.split("lexical as \\(")[1].split("\\), semantic")[0].replaceAll("\\s+"," ");
        var scopes=new ArrayList<PolicyVocabulary.Match>();
        for (var question:questions) {
            assertThat(old.add(question.question())).isTrue();
            var words=PolicyText.terms(question.question());
            var scope=PolicyVocabulary.match(question.question(),words,catalog);
            var terms=scope.expand(words);
            String stmt=lexical.replace(":query",quote(String.join(" | ",terms)))
                    .replace(":codes",quote(String.join(",",PolicyText.codes(terms))));
            setup.append("select '").append(scopes.size()).append(":'||coalesce(string_agg(id::text,','),'') as hits from (")
                    .append(stmt).append(") z;\n");
            scopes.add(scope);
        }
        var results=Pattern.compile("hits = \"(\\d+):([0-9,]*)\"").matcher(postgres(dir,setup.toString()));
        var stats=new TreeMap<String,int[]>();
        int count=0;
        try (var csv=Files.newBufferedWriter(Path.of("target/fresh-"+(dev?"development":"holdout")+".csv"))) {
            csv.write("language,question,expected,policy_route,lexical_pages,recall_at_5\n");
            while (results.find()) {
                int index=Integer.parseInt(results.group(1));
                assertThat(index).isEqualTo(count++);
                var q=questions.get(index);
                var scope=scopes.get(index);
                boolean route=PolicyAnswers.isPolicyQuestion(q.question());
                var pool=new ArrayList<Passage>();
                if (route && !results.group(2).isEmpty()) {
                    for (var key:results.group(2).split(",")) pool.add(pages.get(Integer.parseInt(key)));
                }
                var selected=HybridRetriever.exactMatches(scope,pool);
                var refs=selected.stream().map(Passage::source).toList();
                var totals=stats.computeIfAbsent(q.language(),l->new int[6]);
                if (!route) totals[0]++;
                String recall="";
                if (q.pages().isEmpty()) {
                    totals[1]++;
                    if (!refs.isEmpty()) totals[2]++;
                } else {
                    totals[3]++;
                    double score=PolicyEvaluationTest.recall(q,refs);
                    totals[4]+=(int)(score*2);
                    if (score==1) totals[5]++;
                    recall=String.valueOf(score);
                }
                var expected=q.pages().stream().sorted().map(n->q.file()+"#"+n).toList();
                var seen=refs.stream().map(c->c.title()+"#"+c.page()).toList();
                csv.write(q.language()+",\""+q.question()+"\","+String.join(" ",expected)+","+route+","+String.join(" ",seen)+","+recall+"\n");
            }
        }
        assertThat(count).isEqualTo(questions.size());
        stats.forEach((l,t)->System.out.printf(Locale.ROOT,"Lexical %s missedRoute=%d recall=%.3f complete=%d/%d unsupportedHits=%d/%d%n",
                l,t[0],t[4]/(2.0*t[3]),t[5],t[3],t[2],t[1]));
        stats.forEach((l,t)->{
            assertThat(t[0]).isZero();
            assertThat(t[4]/(2.0*t[3])).isGreaterThanOrEqualTo(.95);
            assertThat(t[2]).isZero();
        });
    }
}
