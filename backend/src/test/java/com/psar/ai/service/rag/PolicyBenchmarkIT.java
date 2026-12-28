package com.psar.ai.service.rag;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.psar.ai.config.AiProperties;
import com.psar.ai.service.chat.ChatProvider;
import com.psar.ai.service.chat.ConversationService.Turn;
import com.psar.ai.service.memory.ChatMemory;
import com.psar.ai.service.rag.Retriever.*;
import com.psar.ai.service.tool.Actor;
import com.psar.audit.service.AuditService;
import com.psar.messaging.outbox.OutboxPublisher;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.ai.ollama.api.OllamaApi;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.net.URI;
import java.nio.file.*;
import java.time.*;
import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Explicit opt-in only. A fresh disposable corpus, real Ollama inference and actual pgvector ranking. */
class PolicyBenchmarkIT {
    private static class Stats {
        final double[] sums=new double[5];
        final List<Long> times=new ArrayList<>();
        int answerable,missing,covered,abstained;
        double add(int column,PolicyCases.Case q,List<Passage> passages) {
            if (q.pages().isEmpty()) return Double.NaN;
            double value=PolicyEvaluationTest.recall(q,passages.stream().map(Passage::source).toList());
            sums[column]+=value;
            return value;
        }
        boolean report(String language) {
            var means=Arrays.stream(sums).map(x->x/answerable).toArray();
            times.sort(Long::compare);
            long p95=times.get((int)Math.ceil(times.size()*.95)-1);
            System.out.printf("%s n=%d recall@5 [keyword,vector,rrf,reranked,with context]=%s cited-pages=%d/%d abstained=%d/%d p95=%dms%n",
                    language,times.size(),Arrays.toString(means),covered,answerable,abstained,missing,p95);
            return means[4]>=.95 && covered>=.95*answerable && abstained==missing && p95<=3000;
        }
    }

    @Test void measure(@TempDir Path files) throws Exception {
        String model=System.getenv("AI_EMBEDDING_MODEL"), chat=System.getenv("AI_CHAT_MODEL");
        assertThat(model).as("Set AI_EMBEDDING_MODEL").isNotBlank();
        assertThat(chat).as("Set AI_CHAT_MODEL").isNotBlank();
        String url=System.getenv().getOrDefault("OLLAMA_BASE_URL","http://localhost:11434");
        double en=Double.parseDouble(System.getenv().getOrDefault("AI_RAG_MIN_EN","0.65"));
        double km=Double.parseDouble(System.getenv().getOrDefault("AI_RAG_MIN_KM","0.65"));
        boolean rerank=Boolean.parseBoolean(System.getenv("AI_RAG_RERANK"));
        var ai=new AiProperties(true,AiProperties.Provider.OLLAMA,null,chat,model,URI.create(url),
                Duration.ofSeconds(45),1024,4000,20,4,8,6,8192,16,2);
        var mapper=new ObjectMapper();
        var embeddings=new PolicyEmbeddings(ai,mapper);
        var client=ChatClient.builder(OllamaChatModel.builder().ollamaApi(OllamaApi.builder().baseUrl(url).build())
                .defaultOptions(OllamaChatOptions.builder().model(chat).temperature(0.0).numPredict(64).build()).build()).build();
        ChatProvider provider=(messages,emit)->client.prompt().messages(messages).stream().content().doOnNext(emit).blockLast(ai.timeout());
        try (var pg=new PostgreSQLContainer<>(DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"))) {
            pg.start();
            var db=new DriverManagerDataSource(pg.getJdbcUrl(),pg.getUsername(),pg.getPassword());
            Flyway.configure().dataSource(db).load().migrate();
            var jdbc=new JdbcTemplate(db);
            var tx=new TransactionTemplate(new DataSourceTransactionManager(db));
            long user=jdbc.queryForObject("insert into users(email,password_hash,role) values ('eval@psar.test','fixture','ADMIN') returning id",Long.class);
            var actor=new Actor(user,Actor.Role.ADMIN);
            var docs=new PolicyDocuments(jdbc,tx,new OutboxPublisher(jdbc,mapper,Clock.systemUTC()),i->actor,ai,mock(AuditService.class));
            ReflectionTestUtils.setField(docs,"directory",files);
            var worker=new PolicyWorker(docs,mapper,jdbc,embeddings,ai,tx);
            for (var f:PolicyCases.FAMILIES) {
                var pdf=new MockMultipartFile("file",f.name(),"application/pdf",PolicyTest.pdf(f.rule(),f.exception()));
                var doc=docs.upload(user,pdf,"PUBLIC",null);
                worker.process(jdbc.queryForObject("select indexing_id from documents where id=?",Long.class,doc.id()));
            }
            var search=new HybridRetriever(new NamedParameterJdbcTemplate(jdbc),i->actor,embeddings,ai);
            ReflectionTestUtils.setField(search,"minEn",en);
            ReflectionTestUtils.setField(search,"minKm",km);
            ReflectionTestUtils.setField(search,"rerank",rerank);
            var answers=new PolicyAnswers(search,mapper,jdbc,ai);
            var report=new TreeMap<String,Stats>();
            System.out.printf("Corpus v1, embedding=%s chat=%s thresholds=%f/%f rerank=%s%n",model,chat,en,km,rerank);
            try (var log=Files.newBufferedWriter(Path.of("target/policy-results.jsonl"))) {
                for (var q:PolicyCases.cases()) {
                    var stats=report.computeIfAbsent(q.language(),x->new Stats());
                    var turn=new Turn(actor,UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),1,
                            ChatMemory.prepare(q.question(),"km".equals(q.language())?"km":"en",8192));
                    String query=answers.query(turn);
                    assertThat(query).as(q.question()).isNotBlank();
                    long start=System.nanoTime();
                    var result=answers.answer(turn,query,provider);
                    long ms=(System.nanoTime()-start)/1_000_000;
                    stats.times.add(ms);
                    var terms=PolicyText.terms(query);
                    var hits=search.candidates(actor,query,terms);
                    for (int j=0;j<2;j++) {
                        boolean lexical=j==0;
                        stats.add(j,q,hits.stream().filter(h->h.lexical()==lexical).map(HybridRetriever.Hit::passage).toList());
                    }
                    double floor=PolicyText.khmer(query)?km:en;
                    stats.add(2,q,HybridRetriever.fuse(hits,terms,floor,false));
                    stats.add(3,q,HybridRetriever.fuse(hits,terms,floor,true));
                    var selected=search.search(actor,query);
                    stats.add(4,q,selected);
                    var refs=result.citations();
                    if (q.pages().isEmpty()) {
                        stats.missing++;
                        if (refs.isEmpty()) stats.abstained++;
                    } else {
                        stats.answerable++;
                        if (PolicyEvaluationTest.recall(q,refs)==1 && refs.stream().allMatch(c->c.title().equals(q.file()))) stats.covered++;
                    }
                    log.write(mapper.writeValueAsString(Map.of("case",q,"ms",ms,"result",result,
                            "retrieved",selected.stream().map(Passage::source).toList())));
                    log.newLine();
                }
            }
            boolean passed=true;
            for (var entry:report.entrySet()) {
                boolean ok=entry.getValue().report(entry.getKey());
                if (!entry.getKey().equals("mixed")) passed &= ok;
            }
            assertThat(passed).as("Inspect target/policy-results.jsonl and review answers manually").isTrue();
        }
    }
}
