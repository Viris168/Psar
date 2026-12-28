package com.psar.ai.service.rag;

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
    @Value("${app.ai.rag.min-en:0.65}") private double minEn;
    @Value("${app.ai.rag.min-km:0.65}") private double minKm;
    @Value("${app.ai.rag.rerank:false}") private boolean rerank;

    static final String ELIGIBLE = """
            from documents d join vector_store v on v.document_id=d.id
            where d.status='READY' and d.is_current and not d.withdrawn and d.audience='PUBLIC'
              and d.embedding_model=:model and d.pipeline=:pipeline
            """;

    // One statement gives the two branches the same snapshot. Use exact cosine search as baseline.
    static final String SEARCH = """
            with eligible as not materialized (
              select d.id,d.file_name,v.chunk_index,v.content,v.metadata,v.terms,v.identifiers,
                     1-(v.embedding <=> cast(:vector as vector)) as similarity
            """ + ELIGIBLE + """
            ), lexical as (
              select *,true as lexical,ts_rank_cd(terms,to_tsquery('simple',:query)) as score,
                     identifiers && string_to_array(:codes,',') as exact_code
              from eligible where terms @@ to_tsquery('simple',:query)
                or identifiers && string_to_array(:codes,',')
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

    @Override public List<Passage> search(Actor actor,String query) {
        check(actor);
        var terms=PolicyText.terms(query);
        if (terms.isEmpty() || terms.size()>256) return List.of();
        var hits=candidates(actor,query,terms);
        return withContext(fuse(hits,terms,PolicyText.khmer(query)?minKm:minEn,rerank));
    }

    List<Hit> candidates(Actor actor, String query, List<String> terms) {
        check(actor);
        var args=parameters();
        args.put("vector",PolicyEmbeddings.vector(embeddings.embed(query)));
        args.put("query",String.join(" | ",terms));
        args.put("codes",String.join(",",PolicyText.codes(terms)));
        check(actor);
        return jdbc.query(SEARCH,args,(r,n)->new Hit(new Passage(
                new Citation(r.getObject("id",UUID.class),r.getInt("chunk_index"),
                        r.getString("file_name"),r.getInt("page")),r.getString("content")),
                r.getDouble("similarity"),r.getBoolean("lexical")));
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

    static List<Passage> fuse(List<Hit> hits,List<String> terms,double floor,boolean rerank) {
        if (!Double.isFinite(floor) || floor<0 || floor>1) throw new IllegalArgumentException("Invalid threshold");
        var seenLex=new HashSet<Citation>();
        var seenVec=new HashSet<Citation>();
        var scores=new HashMap<Passage,Double>();
        for (Hit h:hits) {
            var seen=h.lexical()?seenLex:seenVec;
            if (!seen.add(h.passage().source()) || !(h.similarity()>=floor)) continue;
            scores.merge(h.passage(),1.0/(60+seen.size()),Double::sum);
        }
        Comparator<Passage> byRank=Comparator.<Passage>comparingDouble(scores::get).reversed()
                .thenComparing(p->p.source().documentId()).thenComparingInt(p->p.source().chunkIndex());
        var top=scores.keySet().stream().sorted(byRank).limit(20).toList();
        if (!rerank) return top.stream().limit(5).toList();
        // Optional bounded local reranker prioritizes query term coverage, with RRF as tie breaker.
        var coverage=new HashMap<Passage,Integer>();
        for (var p:top) {
            var present=new HashSet<>(PolicyText.terms(p.text()));
            present.retainAll(terms);
            coverage.put(p,present.size());
        }
        return top.stream().sorted(Comparator.<Passage>comparingInt(coverage::get).reversed()
                .thenComparing(byRank)).limit(5).toList();
    }

    Optional<Passage> passage(Citation source) {
        return read(source.documentId(),source.chunkIndex()).filter(p->p.source().equals(source));
    }

    private Optional<Passage> read(UUID id,int index) {
        var args=parameters();
        args.put("id",id);
        args.put("idx",index);
        return jdbc.query("select d.file_name,v.content,(v.metadata->>'page')::int "+ELIGIBLE+
                " and d.id=:id and v.chunk_index=:idx",args,(r,n)->new Passage(
                new Citation(id,index,r.getString(1),r.getInt(3)),r.getString(2)))
                .stream().findFirst();
    }
}
