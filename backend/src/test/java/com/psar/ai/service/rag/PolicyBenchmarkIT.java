package com.psar.ai.service.rag;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.psar.ai.config.AiProperties;
import org.springframework.jdbc.core.RowMapper;
import com.psar.ai.service.chat.ConversationService.Turn;
import com.psar.ai.service.memory.ChatMemory;
import com.psar.ai.service.rag.Retriever.*;
import com.psar.ai.service.tool.Actor;
import com.psar.audit.service.AuditService;
import com.psar.messaging.outbox.OutboxPublisher;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import com.psar.ai.config.BenchmarkProviders;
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

/** Explicit opt-in only. A fresh disposable corpus, Ollama embeddings, configured passage selection and actual pgvector ranking. */
class PolicyBenchmarkIT {
    private static class Stats {
        final double[] sums=new double[5];
        final List<Long> times=new ArrayList<>();
        int answerable,missing,covered,abstained,referenceHits;
        double add(int column,PolicyCases.Case q,List<Passage> passages) {
            if (q.pages().isEmpty()) return Double.NaN;
            double value=PolicyEvaluationTest.recall(q,passages.stream().map(Passage::source).toList());
            sums[column]+=value;
            return value;
        }
        void restore(ObjectMapper mapper, String line, PolicyCases.Case q) throws Exception {
            var row=mapper.readTree(line);
            var result=mapper.treeToValue(row.get("result"),PolicyAnswers.Answer.class);
            var refs=result.citations();
            times.add(row.get("ms").asLong());
            if (q.pages().isEmpty()) {
                missing++;
                if (row.path("abstained").asBoolean()) abstained++;
            } else {
                answerable++;
                if (PolicyEvaluationTest.recall(q,refs)==1 && refs.stream().allMatch(c->c.title().equals(q.file()))) covered++;
                if (row.path("metrics").path("referenceHit").asBoolean()) referenceHits++;
                var hits=Arrays.asList(mapper.treeToValue(row.get("candidates"),HybridRetriever.Hit[].class));
                for (int i=0;i<2;i++) {
                    boolean lexical=i==0;
                    add(i,q,hits.stream().filter(h->h.lexical()==lexical).map(HybridRetriever.Hit::passage).toList());
                }
                int col=2;
                for (var key:List.of("rrf","reranked","retrieved"))
                    sums[col++]+=PolicyEvaluationTest.recall(q,Arrays.asList(mapper.treeToValue(row.get(key),Citation[].class)));
            }
        }

        boolean report(String language, boolean retrievalOnly) {
            var means=sums.clone();
            for (int i=0;i<means.length;i++) {
                // Reference hits never execute SQL ranking or fusion.
                int samples=i==4?answerable:answerable-referenceHits;
                means[i]=samples==0?Double.NaN:means[i]/samples;
            }
            times.sort(Long::compare);
            long p95=times.get((int)Math.ceil(times.size()*.95)-1);
            if (retrievalOnly) {
                System.out.printf("%s n=%d answerable=%d recall@5 [keyword,vector,rrf,reranked,with context]=%s retrieval-p95=%dms%n",
                        language,times.size(),answerable,Arrays.toString(means),p95);
                return means[4]>=.95;
            }
            System.out.printf("%s n=%d recall@5 [keyword,vector,rrf,reranked,with context]=%s cited-pages=%d/%d abstained=%d/%d p95=%dms%n",
                    language,times.size(),Arrays.toString(means),covered,answerable,abstained,missing,p95);
            return means[4]>=.95 && covered>=.95*answerable && abstained==missing && p95<=3000;
        }
    }

    @Test void measure(@TempDir Path files) throws Exception {
        boolean dev=Boolean.getBoolean("policy.dev");
        boolean fresh=dev || Boolean.getBoolean("policy.fresh");
        var items=dev?FreshPolicies.DEV:FreshPolicies.HOLDOUT;
        record Document(String name,String rule,String exception) {}
        var documents=fresh ? items.stream().map(i->new Document(i.name(),i.rule(),i.exception())).toList()
                : PolicyCases.FAMILIES.stream().map(i->new Document(i.name(),i.rule(),i.exception())).toList();
        var questions=fresh?FreshPolicies.questions(items):PolicyCases.cases();
        String fixture=System.getProperty("policy.fixture","");
        boolean holdout=Set.of("holdout","untouched").contains(fixture);
        if (holdout) {
            record Row(String language,String question,String file,String p1,String p2,String pages,String id) {}
            var rows=List.of(new ObjectMapper().readValue(Path.of(System.getenv("POLICY_DATA")).toFile(),Row[].class));
            assertThat(rows).hasSize(fixture.equals("holdout")?150:15);
            documents=rows.stream().map(x->new Document(x.file(),x.p1(),x.p2())).distinct().toList();
            questions=rows.stream().map(x->new PolicyCases.Case(x.language(),x.question(),x.file(),
                    x.pages().isBlank()?Set.<Integer>of():Arrays.stream(x.pages().split("[+]"))
                            .map(Integer::valueOf).collect(java.util.stream.Collectors.toSet()))).toList();
        }
        boolean independent=!fixture.isEmpty() && !holdout;
        if (independent && !Set.of("independent","blind","alias-dev").contains(fixture))
            throw new IllegalArgumentException("Unknown diagnostic");
        if (independent) {
            if (fresh || !Boolean.getBoolean("policy.retrievalOnly"))
                throw new IllegalArgumentException("Run the independent diagnostic alone without a provider");
            // Frozen comma-free fields, one PDF page per family and no storefront labels.
            var rows=Files.readAllLines(Path.of("../task/evidence/m3-"+fixture+"-fixtures.csv"))
                    .stream().skip(1).map(line->line.split(",",-1)).toList();
            assertThat(rows).hasSize(9).allMatch(r->r.length==5 && r[1].isEmpty());
            documents=rows.stream().map(r->new Document(r[0]+".pdf",r[2],null)).distinct().toList();
            questions=rows.stream().map(r->new PolicyCases.Case(PolicyText.khmer(r[3])?"km":"en",
                    r[3],r[0]+".pdf",r[4].equals("NONE")?Set.<Integer>of():Set.of(1))).toList();
        }
        var catalog=mock(com.psar.catalog.service.CategoryService.class);
        if (fresh && !holdout) when(catalog.activeTree()).thenReturn(items.stream().map(i->
                new com.psar.catalog.dto.response.CategoryTreeResponse(i.code(),i.en(),i.km(),null,List.of())).toList());
        String model=System.getenv("AI_EMBEDDING_MODEL"), chat=System.getenv("AI_CHAT_MODEL");
        assertThat(model).as("Set AI_EMBEDDING_MODEL").isNotBlank();
        assertThat(chat).as("Set AI_CHAT_MODEL").isNotBlank();
        String url=System.getenv().getOrDefault("OLLAMA_BASE_URL","http://localhost:11434");
        double en=Double.parseDouble(System.getenv().getOrDefault("AI_RAG_MIN_EN","0.65"));
        double km=Double.parseDouble(System.getenv().getOrDefault("AI_RAG_MIN_KM","0.65"));
        boolean rerank=Boolean.parseBoolean(System.getenv("AI_RAG_RERANK"));
        boolean retrievalOnly=Boolean.getBoolean("policy.retrievalOnly");
        var selectedProvider = AiProperties.Provider.valueOf(System.getenv().getOrDefault("AI_PROVIDER","deepseek")
                .toUpperCase(java.util.Locale.ROOT));
        String keyName = selectedProvider.name() + "_API_KEY";
        String key = retrievalOnly || selectedProvider == AiProperties.Provider.OLLAMA ? "unused" : System.getenv(keyName);
        if (key == null || key.isBlank()) throw new IllegalStateException("Set " + keyName);
        String providerName = selectedProvider.name().toLowerCase(java.util.Locale.ROOT);
        var ai=new AiProperties(true,selectedProvider,selectedProvider==AiProperties.Provider.GEMINI?key:null,
                selectedProvider==AiProperties.Provider.DEEPSEEK?key:null,chat,model,URI.create(url),
                Duration.ofSeconds(45),1024,4000,20,4,8,6,8192,16,2);
        var mapper=new ObjectMapper();
        var embeddings=new PolicyEmbeddings(ai,mapper);
        try (var context=retrievalOnly?null:BenchmarkProviders.open(ai);
             var pg=new PostgreSQLContainer<>(DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"))) {
            var metrics=new LinkedHashMap<String,Object>();
            var provider=retrievalOnly?null:BenchmarkProviders.measured(context,metrics);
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
            var originals=new HashMap<Citation,String>();
            for (var f:documents) {
                var pdf=new MockMultipartFile("file",f.name(),"application/pdf",f.exception()==null?PolicyTest.pdf(f.rule()):PolicyTest.pdf(f.rule(),f.exception()));
                var doc=docs.upload(user,pdf,"PUBLIC",null);
                originals.put(new Citation(doc.id(),0,f.name(),1),f.rule());
                if (f.exception()!=null) originals.put(new Citation(doc.id(),1,f.name(),2),f.exception());
                worker.process(jdbc.queryForObject("select indexing_id from documents where id=?",Long.class,doc.id()));
            }
            assertThat(jdbc.queryForObject("select count(*) from vector_store",Integer.class))
                    .isEqualTo(originals.size());
            // Capture the actual ranked input once per turn, including in provider mode.
            var timedJdbc=new NamedParameterJdbcTemplate(jdbc) {
                Map<String,?> args;
                String statement;
                @Override public <T> List<T> query(String sql,Map<String,?> params,RowMapper<T> reader) {
                    if (sql.equals(HybridRetriever.SEARCH) || sql.equals(HybridRetriever.PRESELECTED)) {
                        statement=sql;
                        args=params;
                    }
                    return super.query(sql,params,reader);
                }
                // A second execution outside answer timing profiles the two LIMIT branches.
                void profile() throws Exception {
                    if (args==null) return;
                    var plan=mapper.readTree(queryForObject("explain (analyze, format json) "+statement,
                            args,String.class));
                    for (var node:plan.findParents("Node Type")) {
                        if (!"Append".equals(node.path("Node Type").asText())) continue;
                        var branches=node.path("Plans");
                        if (branches.size()!=2) continue;
                        for (int i=0;i<2;i++) {
                            var ms=branches.get(i).get("Actual Total Time");
                            if (ms!=null) metrics.put(i==0?"keywordMs":"vectorMs",ms.asDouble());
                        }
                        break;
                    }
                    args=null;
                }
            };
            var search=new HybridRetriever(timedJdbc,i->actor,text->{
                long start=System.nanoTime();
                var vector=embeddings.embed(text);
                metrics.put("embeddingUs",(System.nanoTime()-start)/1000);
                return vector;
            },ai,catalog) {
                List<Hit> hits;
                List<Passage> selected;
                long retrievalMs;
                @Override List<Hit> candidates(Actor who,String query,List<String> terms,String english) {
                    metrics.put("candidateSearch",true);
                    hits=super.candidates(who,query,terms,english);
                    return hits;
                }
                @Override public List<Passage> search(Actor who,String query) {
                    long start=System.nanoTime();
                    hits=List.of();
                    selected=super.search(who,query);
                    retrievalMs=(System.nanoTime()-start)/1_000_000;
                    return selected;
                }
            };
            ReflectionTestUtils.setField(search,"minEn",en);
            ReflectionTestUtils.setField(search,"minKm",km);
            ReflectionTestUtils.setField(search,"rerank",rerank);
            boolean parallel=Boolean.parseBoolean(System.getenv("AI_RAG_PARALLEL"));
            ReflectionTestUtils.setField(search,"parallel",parallel);
            boolean cache=Boolean.parseBoolean(System.getenv("AI_RAG_CACHE"));
            if (cache) {
                assertThat(Boolean.parseBoolean(System.getenv("AI_REDIS_ENABLED"))).isTrue();
                String host=System.getenv().getOrDefault("AI_REDIS_HOST","127.0.0.1");
                int port=Integer.parseInt(System.getenv("AI_REDIS_PORT"));
                try (var client=new redis.clients.jedis.Jedis(host,port,1000)) {
                    assertThat(client.ping()).isEqualTo("PONG");
                }
                search.configureCache(new com.psar.ai.service.memory.MemoryCache.Redis(host,port),mapper,true);
            }
            System.out.printf("Redis cache=%s parallel=%s%n",cache,parallel);
            boolean fallback=Boolean.parseBoolean(System.getenv("AI_RAG_LEXICAL_FALLBACK"));
            ReflectionTestUtils.setField(search,"lexicalFallback",fallback);
            System.out.println("Lexical fallback: "+fallback);
            var answers=new PolicyAnswers(search,mapper,jdbc,ai);
            int errors=0;
            var report=new TreeMap<String,Stats>();
            System.out.printf("Corpus %s, provider=%s embedding=%s chat=%s thresholds=%f/%f rerank=%s%n",independent || holdout?fixture:dev?"dev":fresh?"fresh":"v1",retrievalOnly?"none":providerName,model,chat,en,km,rerank);
            var output=Path.of(System.getenv().getOrDefault("POLICY_OUTPUT","target")).resolve((independent || holdout?fixture+"-":dev?"dev-":fresh?"fresh-":"policy-")+(retrievalOnly?"retrieval":"results")+".jsonl");
            String signature=BenchmarkCheckpoint.signature(mapper,List.of(model,chat,en,km,rerank,fallback,parallel,cache,documents,
                    catalog.activeTree(),ai.maxContextTokens(),ai.maxOutputTokens()));
            if (retrievalOnly && Boolean.getBoolean("policy.repeat")) {
                var twice=new ArrayList<>(questions);
                twice.addAll(questions);
                questions=twice;
            }
            var saved=!retrievalOnly && Boolean.getBoolean("policy.resume")
                    ?BenchmarkCheckpoint.load(mapper,output,signature,questions):List.<String>of();
            if (Files.exists(output)) Files.move(output,output.resolveSibling(output.getFileName()+"."+UUID.randomUUID()));
            try (var log=Files.newBufferedWriter(output,StandardOpenOption.CREATE_NEW)) {
                // Keep pacing outside the measured turn. Run only one live corpus at a time.
                long nextCall=0;
                long spacing=Duration.ofMillis(Long.getLong("policy.intervalMs",5000L)).toNanos();
                for (int n=0;n<saved.size();n++) {
                    var q=questions.get(n);
                    report.computeIfAbsent(q.language(),x->new Stats()).restore(mapper,saved.get(n),q);
                    log.write(saved.get(n));
                    log.newLine();
                }
                log.flush();
                System.out.println("Resumed "+saved.size()+" compatible completed cases");
                for (var q:questions.subList(saved.size(),questions.size())) {
                    if (!retrievalOnly && nextCall!=0) {
                        long pause=nextCall-System.nanoTime();
                        if (pause>0) Thread.sleep(Duration.ofNanos(pause));
                    }
                    metrics.clear();
                    var stats=report.computeIfAbsent(q.language(),x->new Stats());
                    var turn=new Turn(actor,UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),1,
                            ChatMemory.prepare(q.question(),"km".equals(q.language())?"km":"en",8192));
                    String query=answers.query(turn);
                    if (query==null) {
                        errors++;
                        log.write(mapper.writeValueAsString(Map.of("case",q,"failure","routing_miss","metrics",metrics)));
                        log.newLine();
                        continue;
                    }
                    long start=System.nanoTime();
                    PolicyAnswers.Answer result;
                    try {
                        result=retrievalOnly?null:answers.answer(turn,query,provider);
                    } catch (RuntimeException failure) {
                        String reason=metrics.containsKey("calls")?"provider_error":"pipeline_error";
                        for (Throwable cause=failure; cause!=null; cause=cause.getCause()) {
                            if (cause instanceof com.google.genai.errors.ApiException api) reason="HTTP_"+api.code();
                            if (cause instanceof java.util.concurrent.TimeoutException) reason="timeout";
                        }
                        boolean invalid=Set.of("Malformed policy selection","Empty policy selection","Invalid policy selection")
                                .contains(String.valueOf(failure.getMessage()));
                        if (invalid) reason="invalid_selection";
                        log.write(mapper.writeValueAsString(Map.of("case",q,"failure",reason,"metrics",metrics,
                                "ms",(System.nanoTime()-start)/1_000_000,"retrieved",search.selected==null?List.of():
                                        search.selected.stream().map(Passage::source).toList())));
                        if (invalid) {
                            log.newLine();
                            log.flush();
                            nextCall=System.nanoTime()+spacing;
                            errors++;
                            continue;
                        }
                        log.newLine();
                        throw new AssertionError("Live evaluation stopped at "+reason);
                    }
                    if (metrics.containsKey("calls")) nextCall=System.nanoTime()+spacing;
                    long answerMs=(System.nanoTime()-start)/1_000_000;
                    if (retrievalOnly) search.search(actor,query);
                    if (cache) {
                        boolean searched=metrics.containsKey("candidateSearch");
                        metrics.put("referenceHit",!searched && !search.selected.isEmpty());
                        if (searched) metrics.put("vectorHit",!metrics.containsKey("embeddingUs"));
                    }
                    timedJdbc.profile();
                    var selected=search.selected;
                    long retrievalMs=search.retrievalMs;
                    stats.times.add(retrievalOnly?retrievalMs:answerMs);
                    if (q.pages().isEmpty()) stats.missing++;
                    else stats.answerable++;
                    var terms=PolicyText.terms(query);
                    var hits=search.hits;
                    for (int j=0;j<2;j++) {
                        boolean lexical=j==0;
                        stats.add(j,q,hits.stream().filter(h->h.lexical()==lexical).map(HybridRetriever.Hit::passage).toList());
                    }
                    double floor=PolicyText.khmer(query)?km:en;
                    start=System.nanoTime();
                    var fused=HybridRetriever.fusedCandidates(hits,floor);
                    long fusionUs=(System.nanoTime()-start)/1000;
                    stats.add(2,q,fused);
                    start=System.nanoTime();
                    var reranked=HybridRetriever.rerank(fused,terms);
                    long rerankUs=(System.nanoTime()-start)/1_000;
                    boolean profiled=metrics.containsKey("candidateSearch");
                    if (profiled) {
                        metrics.put("rrfUs",fusionUs);
                        metrics.put("rerankUs",rerankUs);
                    } else if (!q.pages().isEmpty() && Boolean.TRUE.equals(metrics.get("referenceHit"))) {
                        stats.referenceHits++;
                    }
                    stats.add(3,q,reranked);
                    stats.add(4,q,selected);
                    var row=new LinkedHashMap<String,Object>();
                    row.put("case",q);
                    row.put("signature",signature);
                    row.put("metrics",metrics);
                    row.put("rrf",fused.stream().map(Passage::source).toList());
                    row.put("reranked",reranked.stream().map(Passage::source).toList());
                    row.put("retrievalMs",retrievalMs);
                    if (profiled) row.put("fusionWithRerankUs",rerankUs+fusionUs);
                    row.put("retrieved",selected.stream().map(Passage::source).toList());
                    row.put("candidates",hits);
                    if (!retrievalOnly) {
                        var refs=result.citations();
                        for (var ref:refs) {
                            assertThat(originals).containsKey(ref);
                            assertThat(result.text()).contains(originals.get(ref));
                        }
                        if (q.pages().isEmpty()) {
                            if (result.equals(PolicyAnswers.unsupported(turn))) stats.abstained++;
                        } else if (PolicyEvaluationTest.recall(q,refs)==1
                                && refs.stream().allMatch(c->c.title().equals(q.file()))) {
                            stats.covered++;
                        }
                        row.put("ms",answerMs);
                        row.put("result",result);
                        row.put("abstained",result.equals(PolicyAnswers.unsupported(turn)));
                        row.put("path",metrics.containsKey("calls")?providerName:refs.isEmpty()?"no-evidence":"extractive");
                    }
                    log.write(mapper.writeValueAsString(row));
                    log.newLine();
                    log.flush();
                }
            }
            boolean passed=errors==0;
            for (var entry:report.entrySet()) {
                boolean ok=entry.getValue().report(entry.getKey(),retrievalOnly);
                if (!entry.getKey().equals("mixed")) passed &= ok;
            }
            assertThat(passed).as("Inspect %s and review live answers separately",output).isTrue();
        }
    }
}
