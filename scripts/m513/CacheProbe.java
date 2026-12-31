package com.psar.ai.service.rag;

import com.psar.ai.service.memory.MemoryCache;
import com.psar.ai.service.metrics.CacheCounters;
import com.psar.ai.service.tool.Actor;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.*;
import java.util.*;

public class CacheProbe {
    public static void main(String[] args) {
        var store=new MemoryCache(){
            final Map<String,String> rows=new HashMap<>();
            public String get(String key){return rows.get(key);}
            public void put(String k,String v){rows.put(k,v);}
            public List<String> getSessions(List<String> keys){throw new UnsupportedOperationException();}
            public boolean replace(String k,String p,String v){throw new UnsupportedOperationException();}
            public void delete(String k){rows.remove(k);}
        };
        var cache=new PolicyCache(store,new ObjectMapper());
        var actor=new Actor(1,Actor.Role.CUSTOMER);
        var rows=new BufferedReader(new InputStreamReader(System.in)).lines().toList();
        for(int pass=1;pass<=2;pass++){
            var counters=new CacheCounters();
            for(String row:rows) {
                var q=row.split("\\t")[2];
                if(!PolicyAnswers.isPolicyQuestion(q)) continue;
                cache.vector(PolicyCache.key(actor,"fixture",q),()->{
                    var v=new float[768]; v[0]=1; return v;
                },counters);
            }
            var s=counters.snapshot();
            System.out.printf("Policy vector replay %d hits=%d misses=%d%n",pass,s.vectorHits(),s.vectorMisses());
        }
    }
}
