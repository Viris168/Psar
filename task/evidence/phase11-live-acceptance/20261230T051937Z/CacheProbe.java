package com.psar.ai.service.rag;

import com.psar.PsarApplication;
import com.psar.ai.service.metrics.CacheCounters;
import com.psar.ai.service.tool.Actor;
import org.springframework.boot.SpringApplication;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.List;

// Isolated synthetic acceptance database only. No chat or provider request.
public class CacheProbe {
    public static void main(String[] args) {
        try (var ctx = SpringApplication.run(PsarApplication.class,args)) {
            var db = ctx.getBean(JdbcTemplate.class);
            var resolver = ctx.getBean(Actor.Resolver.class);
            var actors = db.queryForList("select id from users where email in ('customer1@acceptance.invalid','customer2@acceptance.invalid') order by email",Long.class)
                    .stream().map(resolver::requireActive).toList();
            var search = ctx.getBean(HybridRetriever.class);
            var stats = ctx.getBean(CacheCounters.class);
            var tx = new TransactionTemplate(ctx.getBean(PlatformTransactionManager.class));
            tx.executeWithoutResult(state -> {
                state.setRollbackOnly();
                System.out.println("PROBE step,ms,refs_hit,refs_miss,vectors_hit,vectors_miss,pages");
                var cold = measure("cold",search,stats,actors.getFirst());
                var warm = measure("warm",search,stats,actors.getFirst());
                var other = measure("other_customer",search,stats,actors.getLast());
                if (cold.isEmpty() || !cold.equals(warm) || !cold.equals(other)) throw new AssertionError();
                var id = cold.getFirst().source().documentId();
                if (db.update("update documents set is_current=false,withdrawn=true where id=?",id)!=1) throw new AssertionError();
                var changed = measure("withdrawn",search,stats,actors.getFirst());
                if (changed.stream().anyMatch(p->id.equals(p.source().documentId()))) throw new AssertionError();
            });
            measure("restored",search,stats,actors.getFirst());
        }
    }
    static List<Retriever.Passage> measure(String step, HybridRetriever search, CacheCounters stats, Actor actor) {
        var b = stats.snapshot();
        long start = System.nanoTime();
        var results = search.search(actor,"RK831 return rules and time limit for a new customer");
        double ms = (System.nanoTime()-start)/1e6;
        var a = stats.snapshot();
        System.out.printf("PROBE %s,%.3f,%d,%d,%d,%d,%s%n",step,ms,a.referenceHits()-b.referenceHits(),
                a.referenceMisses()-b.referenceMisses(),a.vectorHits()-b.vectorHits(),a.vectorMisses()-b.vectorMisses(),
                String.join("|",results.stream().map(p->p.source().title()+"#"+p.source().page()).toList()));
        return results;
    }
}
