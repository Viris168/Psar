package com.psar.ai.service.rag;

import com.psar.catalog.service.CategoryService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.psar.ai.service.memory.MemoryCache;
import com.psar.ai.service.metrics.CacheCounters;
import org.springframework.beans.factory.annotation.Autowired;
import java.util.concurrent.FutureTask;
import com.psar.ai.config.AiProperties;
import com.psar.ai.service.tool.Actor;
import com.psar.common.exception.ForbiddenException;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.*;

@Service
@RequiredArgsConstructor
@ConditionalOnProperty(name="app.ai.rag.enabled",havingValue="true")
public class HybridRetriever implements Retriever {
    private final NamedParameterJdbcTemplate jdbc;
    private final Actor.Resolver actors;
    private final Embeddings embeddings;
    private final AiProperties ai;
    private final CategoryService categories;
    @Value("${app.ai.rag.min-en:0.65}") private double minEn;
    @Value("${app.ai.rag.min-km:0.65}") private double minKm;
    @Value("${app.ai.rag.rerank:false}") private boolean rerank;

    @Value("${app.ai.rag.lexical-fallback:false}") private boolean lexicalFallback;

    private PolicyCache cache;
    @Autowired(required=false)
    private com.psar.catalog.service.PublicProductAliasService catalogAliases;
    @Autowired(required=false)
    private CacheCounters cacheCounters = new CacheCounters();
    @Value("${app.ai.rag.parallel:false}") private boolean parallel;

    @Autowired(required=false)
    void configureCache(MemoryCache redis,ObjectMapper json,@Value("${app.ai.rag.cache:false}") boolean enabled) {
        if (enabled) cache=new PolicyCache(redis,json);
    }

    static final String ELIGIBLE = """
            from documents d join vector_store v on v.document_id=d.id
            where d.status='READY' and d.is_current and not d.withdrawn and d.audience='PUBLIC'
              and d.embedding_model=:model and d.pipeline=:pipeline
            """;

    // One statement gives the two branches the same snapshot. Use exact cosine search as baseline.
    private static final String TEMPLATE = """
            with eligible as not materialized (
              select v.id as vector_id,d.id,d.file_name,v.chunk_index,v.content,v.metadata,v.terms,v.identifiers,
                     %s as similarity
            """ + ELIGIBLE + """
            ), lexical as (
              select *,true as lexical,ts_rank_cd(terms,to_tsquery('simple',:query)) as score,
                     identifiers && string_to_array(:codes,',') as exact_code
              from eligible where %s
              order by exact_code desc,score desc,id,chunk_index limit 20
            ), semantic as (
              select *,false as lexical,similarity as score,false as exact_code
              from eligible order by similarity desc,id,chunk_index limit 20
            )
            select id,file_name,chunk_index,content,(metadata->>'page')::int as page,similarity,
                   lexical,score,exact_code from lexical
            union all
            select id,file_name,chunk_index,content,(metadata->>'page')::int,similarity,
                   lexical,score,exact_code from semantic
            order by lexical desc,exact_code desc,score desc,id,chunk_index
            """;

    private static final String REVISION = """
            select coalesce(string_agg(id::text,',' order by id),'') from documents
            where status='READY' and is_current and not withdrawn and audience='PUBLIC'
              and embedding_model=:model and pipeline=:pipeline
            """;

    // Preselect by rank while Ollama runs. The final query still applies the visibility
    // predicate and computes pgvector distances for all admitted lexical candidates.
    private static final String KEYS = """
            select v.id
            """ + ELIGIBLE + """
              and (v.terms @@ to_tsquery('simple',:query) or v.identifiers && string_to_array(:codes,','))
            order by (v.identifiers && string_to_array(:codes,',')) desc,
                     ts_rank_cd(v.terms,to_tsquery('simple',:query)) desc,d.id,v.chunk_index limit 20
            """;
    private static final String COSINE = "1-(v.embedding <=> cast(:vector as vector))";
    private static final String BEST = "greatest("+COSINE+",1-(v.embedding <=> cast(:english as vector)))";
    private static final String TERMS = "terms @@ to_tsquery('simple',:query) or identifiers && string_to_array(:codes,',')";
    private static final String IDS = "vector_id in (:ids)";
    static final String SEARCH = TEMPLATE.formatted(COSINE,TERMS);
    static final String PRESELECTED = TEMPLATE.formatted(COSINE,IDS);
    private static final String BILINGUAL = TEMPLATE.formatted(BEST,TERMS);
    private static final String BILINGUAL_PRESELECTED = TEMPLATE.formatted(BEST,IDS);

    private String revision() {
        return PolicyCache.digest(jdbc.queryForObject(REVISION,parameters(),String.class));
    }

    record Hit(Passage passage, double similarity, boolean lexical) {}

    void check(Actor actor) {
        if (!ai.enabled() || !actor.equals(actors.requireActive(actor.userId())) || !actor.allows(Actor.Capability.PUBLIC_POLICY))
            throw new ForbiddenException("Policy unavailable");
    }

    private Map<String,Object> parameters() {
        var args=new HashMap<String,Object>();
        args.put("model",ai.embeddingModel());
        args.put("pipeline",PolicyText.PIPELINE);
        return args;
    }

    PolicyVocabulary.Match scope(String query) {
        return PolicyVocabulary.match(query,PolicyText.terms(query),categories.activeTree(),aliases(query));
    }

    private List<PolicyVocabulary.Alias> aliases(String query) {
        return catalogAliases==null?List.of():catalogAliases.find(query).stream()
                .map(a->new PolicyVocabulary.Alias(a.sku(),a.name(),a.nameKh())).toList();
    }

    @Override public List<Passage> search(Actor actor,String query) {
        check(actor);
        var terms=PolicyText.terms(query);
        if (terms.isEmpty() || terms.size()>256) return List.of();
        var tree=categories.activeTree();
        var aliases=aliases(query);
        var scope=PolicyVocabulary.match(query,terms,tree,aliases);
        if (scope.ambiguous()) return List.of();
        String key=null;
        if (cache!=null) {
            key=PolicyCache.key(actor,ai.embeddingModel(),query)+":refs:"+
                    PolicyCache.digest(List.of("scope-v5",revision(),tree,aliases,minEn,minKm,rerank,lexicalFallback));
            var cached=cache.lookup(key,this::passage);
            boolean usable = cached.isPresent() && scope.coversRequest(cached.get());
            cacheCounters.reference(usable);
            if (usable) {
                check(actor);
                return cached.get();
            }
        }
        String english=scope.englishSearch(query);
        if (!english.isEmpty()) {
            var expanded=new LinkedHashSet<>(terms);
            expanded.addAll(PolicyText.terms(english));
            if (expanded.size()<=256) terms=List.copyOf(expanded);
        }
        // Keep the original semantic search. Additional English hits must pass
        // the same actor, score, product and evidence checks as the original.
        var hits=candidates(actor,query,scope.expand(terms),english);
        var ranked=rank(hits,terms,scope,PolicyText.khmer(query)?minKm:minEn,rerank);
        if (ranked.isEmpty() && !scope.scoped() && lexicalFallback) ranked=literalMatches(hits,terms);
        var context=withContext(ranked);
        if (!scope.coversRequest(context)) return List.of();
        if (cache!=null) cache.remember(key,context);
        return context;
    }

    List<Hit> candidates(Actor actor, String query, List<String> terms) {
        return candidates(actor,query,terms,"");
    }

    List<Hit> candidates(Actor actor,String query,List<String> terms,String english) {
        check(actor);
        var args=parameters();
        if (!english.isEmpty()) args.put("english",embed(actor,english));

        args.put("query",String.join(" | ",terms));
        args.put("codes",String.join(",",PolicyText.codes(terms)));
        String full=english.isEmpty()?SEARCH:BILINGUAL;
        String sql=full;
        String before=null;
        if (parallel) {
            var work=new FutureTask<>(()->embed(actor,query));
            Thread.startVirtualThread(work);
            try {
                before=revision();
                var keys=jdbc.queryForList(KEYS,args,UUID.class);
                args.put("vector",work.get());
                args.put("ids",keys.isEmpty()?Collections.singletonList(null):keys);
                sql=english.isEmpty()?PRESELECTED:BILINGUAL_PRESELECTED;
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Retrieval interrupted");
            } catch (java.util.concurrent.ExecutionException ex) {
                throw new IllegalStateException("Embedding unavailable",ex.getCause());
            } finally { work.cancel(true); }
        } else args.put("vector",embed(actor,query));
        check(actor);
        var hits=fetch(sql,args);
        if (before!=null && !before.equals(revision())) {
            check(actor);
            return fetch(full,args);
        }
        return hits;
    }

    private List<Hit> fetch(String sql,Map<String,Object> args) {
        return jdbc.query(sql,args,(r,n)->new Hit(new Passage(
                new Citation(r.getObject("id",UUID.class),r.getInt("chunk_index"),
                        r.getString("file_name"),r.getInt("page")),r.getString("content")),
                r.getDouble("similarity"),r.getBoolean("lexical")));
    }

    private String embed(Actor actor,String query) {
        var vector=cache==null?embeddings.embed(query):
                cache.vector(PolicyCache.key(actor,ai.embeddingModel(),query),()->embeddings.embed(query),cacheCounters);
        return PolicyEmbeddings.vector(vector);
    }

    private List<Passage> withContext(List<Passage> ranked) {
        if (ranked.isEmpty()) return ranked;
        // The next page can qualify a rule even when it shares no query terms.
        var anchor=ranked.getFirst().source();
        var context=new LinkedHashSet<>(ranked);
        for (int offset:new int[]{1,-1}) {
            int idx=anchor.chunkIndex()+offset;
            if (idx<0 || context.size()>=5) continue;
            read(anchor.documentId(),idx).ifPresent(context::add);
        }
        return List.copyOf(context);
    }

    // Exact product + policy terms are independent lexical evidence, even for weak
    // cross-language cosine scores. Never admit a passage on product overlap alone.
    static List<Passage> rank(List<Hit> hits,List<String> terms,PolicyVocabulary.Match scope,
                              double floor,boolean rerank) {
        if (scope.ambiguous()) return List.of();
        var exact=exactMatches(scope,hits.stream().filter(h->Double.isFinite(h.similarity()))
                .map(Hit::passage).distinct().toList());
        // Fusion is a ranking signal, not an authorization or evidence decision.
        // A weak lexical-only hit may reach the answer stage only if the scoped
        // subject and requested topics are corroborated. Preserve the cosine
        // gate for otherwise unsupported/unscoped hits and the opt-in fallback.
        var admissible = new HashSet<Citation>();
        for (var hit:hits) if (Double.isFinite(hit.similarity()) && hit.similarity()>=floor)
            admissible.add(hit.passage().source());
        exact.forEach(p->admissible.add(p.source()));
        var top = fusedOrder(hits,floor).stream().filter(p->admissible.contains(p.source())).limit(20).toList();
        var ranked = rerank ? rerank(top,terms) : top.stream().limit(5).toList();
        if (exact.isEmpty()) return ranked;
        var result=new LinkedHashSet<>(ranked);
        result.retainAll(exact);
        result.addAll(exact);
        return result.stream().limit(5).toList();
    }

    static List<Passage> exactMatches(PolicyVocabulary.Match scope,List<Passage> pool) {
        if (!scope.scoped()) return List.of();
        return scope.evidence(pool);
    }

    // Optional lexical recovery after an empty fusion. Never admit an arbitrary nearest neighbour.
    static List<Passage> literalMatches(List<Hit> hits,List<String> terms) {
        var lexical=hits.stream().filter(h->h.lexical() && Double.isFinite(h.similarity()))
                .map(Hit::passage).distinct().toList();
        var codes=Arrays.stream(PolicyText.codes(terms))
                .filter(code->code.matches(".*[a-z].*")).toList();
        if (!codes.isEmpty()) {
            return lexical.stream().filter(p->PolicyText.terms(p.source().title()+" "+p.text())
                    .containsAll(codes)).limit(5).toList();
        }
        var semantic=hits.stream().filter(h->!h.lexical() && Double.isFinite(h.similarity()))
                .map(Hit::passage).toList();
        if (lexical.isEmpty() || semantic.isEmpty()) return List.of();
        var best=semantic.getFirst();
        if (!lexical.contains(best)) return List.of();
        var common=new HashSet<>(PolicyText.terms(best.text()));
        common.retainAll(terms);
        if (common.size()<2) return List.of();
        // Require a term unique to this document among the competing vector hits.
        boolean competitor=false;
        for (var other:semantic) {
            if (other.source().documentId().equals(best.source().documentId())) continue;
            competitor=true;
            common.removeAll(PolicyText.terms(other.text()));
        }
        return competitor && !common.isEmpty()?List.of(best):List.of();
    }

    static List<Passage> fuse(List<Hit> hits,List<String> terms,double floor,boolean rerank) {
        var top=fusedCandidates(hits,floor);
        return rerank ? rerank(top,terms) : top.stream().limit(5).toList();
    }

    static List<Passage> fusedCandidates(List<Hit> hits,double floor) {
        return fusedOrder(hits,floor).stream().limit(20).toList();
    }

    private static List<Passage> fusedOrder(List<Hit> hits,double floor) {
        if (!Double.isFinite(floor) || floor<0 || floor>1) throw new IllegalArgumentException("Invalid threshold");
        var seenLex=new HashSet<Citation>();
        var seenVec=new HashSet<Citation>();
        var scores=new HashMap<Citation,Double>();
        var passages=new HashMap<Citation,Passage>();
        for (Hit h:hits) {
            // Lexical membership was established by the authorized SQL branch.
            // The semantic branch alone is subject to its cosine threshold.
            if (!Double.isFinite(h.similarity()) || (!h.lexical() && h.similarity()<floor)) continue;
            var key=h.passage().source();
            var seen=h.lexical()?seenLex:seenVec;
            if (!seen.add(key)) continue;
            passages.putIfAbsent(key,h.passage());
            scores.merge(key,1.0/(60+seen.size()),Double::sum);
        }
        Comparator<Citation> byRank=Comparator.<Citation>comparingDouble(scores::get).reversed()
                .thenComparing(Citation::documentId).thenComparingInt(Citation::chunkIndex);
        return scores.keySet().stream().sorted(byRank).map(passages::get).toList();
    }

    static List<Passage> rerank(List<Passage> top,List<String> terms) {
        // Optional bounded local reranker prioritizes query term coverage, with RRF as tie breaker.
        var coverage=new HashMap<Passage,Integer>();
        for (var p:top) {
            var present=new HashSet<>(PolicyText.terms(p.text()));
            present.retainAll(terms);
            coverage.put(p,present.size());
        }
        return top.stream().sorted(Comparator.<Passage>comparingInt(coverage::get).reversed()).limit(5).toList();
    }

    Optional<Passage> passage(Citation source) {
        return read(source.documentId(),source.chunkIndex()).filter(p->p.source().equals(source));
    }

    Optional<Passage> read(UUID id,int index) {
        var args=parameters();
        args.put("id",id);
        args.put("idx",index);
        return jdbc.query("select d.file_name,v.content,(v.metadata->>'page')::int "+ELIGIBLE+
                " and d.id=:id and v.chunk_index=:idx",args,(r,n)->new Passage(
                new Citation(id,index,r.getString(1),r.getInt(3)),r.getString(2)))
                .stream().findFirst();
    }
}
