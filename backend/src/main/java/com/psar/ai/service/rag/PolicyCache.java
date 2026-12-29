package com.psar.ai.service.rag;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.psar.ai.service.memory.MemoryCache;
import com.psar.ai.service.metrics.CacheCounters;
import com.psar.ai.service.rag.Retriever.*;
import com.psar.ai.service.tool.Actor;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Function;
import java.util.function.Supplier;

/** Redis is optional. Only query vectors and references, never prompts, answers or PDF text. */
final class PolicyCache {
    private final MemoryCache store;
    private final ObjectMapper json;
    PolicyCache(MemoryCache store,ObjectMapper json) {
        this.store=store;
        this.json=json;
    }

    static String key(Actor actor,String model,String query) {
        return "psar:rag:2:"+digest(List.of(actor.userId(),actor.role(),model,PolicyText.PIPELINE,query));
    }

    static String digest(Object value) {
        return PolicyText.hash(value.toString().getBytes(StandardCharsets.UTF_8));
    }

    float[] vector(String key,Supplier<float[]> load) {
        return vector(key,load,null);
    }

    float[] vector(String key,Supplier<float[]> load,CacheCounters counters) {
        String name=key+":embedding";
        try {
            String value=store.get(name);
            if (value!=null && value.length()<32768) {
                var result=json.readValue(value,float[].class);
                PolicyEmbeddings.vector(result);
                if (counters!=null) counters.vector(true);
                return result;
            }
        } catch (Exception ignored) { /* Corrupt or unavailable cache. */ }
        if (counters!=null) counters.vector(false);
        var result=load.get();
        String encoded=PolicyEmbeddings.vector(result);
        try { store.put(name,encoded); } catch (RuntimeException ignored) { }
        return result;
    }

    Optional<List<Passage>> lookup(String key,Function<Citation,Optional<Passage>> read) {
        Citation[] refs;
        try {
            String value=store.get(key);
            if (value==null || value.length()>16384) return Optional.empty();
            refs=json.readValue(value,Citation[].class);
            if (refs==null || refs.length==0 || refs.length>5 || new HashSet<>(List.of(refs)).size()!=refs.length)
                return Optional.empty();
        } catch (Exception ignored) { return Optional.empty(); }
        var result=new ArrayList<Passage>();
        for (var ref:refs) {
            if (ref.documentId()==null || ref.title()==null) return Optional.empty();
            var current=read.apply(ref);
            if (current.isEmpty()) return Optional.empty();
            result.add(current.get());
        }
        return Optional.of(List.copyOf(result));
    }

    void remember(String key,List<Passage> passages) {
        if (passages.isEmpty()) return;
        try { store.put(key,json.writeValueAsString(passages.stream().map(Passage::source).toList())); }
        catch (Exception ignored) { /* A cache write never changes a verified answer. */ }
    }
}
