package com.psar.ai.service.memory;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.psar.ai.service.chat.ConversationService.Turn;
import com.psar.ai.service.memory.ChatMemory.Pair;
import com.psar.ai.service.tool.Actor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;

@Service
public class MemoryManager {
    private final ObjectProvider<MemoryCache> caches;
    private final ObjectProvider<MemoryPolicyService> policies;
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final Workflow workflow;

    public MemoryManager(ObjectProvider<MemoryCache> caches, ObjectProvider<MemoryPolicyService> policies,
                         JdbcTemplate jdbc, ObjectMapper mapper,
                         @Value("${app.ai.memory.workflow:product-search-v2}") String release) {
        this.caches = caches;
        this.policies = policies;
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.workflow = Workflow.load(release);
    }

    public record Invalidated(long user, java.util.UUID conversation, long revision) {}

    @TransactionalEventListener
    public void invalidate(Invalidated event) {
        var cache = caches.getIfAvailable();
        if (cache == null) return;
        for (var role : com.psar.ai.service.tool.Actor.Role.values()) {
            String key = event.user() + ":" + role + ":" + event.conversation();
            cache.delete("psar:ai:state:" + key);
            cache.delete("psar:ai:history:" + key + ":" + event.revision());
        }
    }

    record Snapshot(List<Pair> pairs) {
        Snapshot {
            // Jackson wraps invalid cached records as decoding failures, so JDBC can refill them.
            if (pairs == null || pairs.stream().anyMatch(pair ->
                    pair == null || pair.question() == null || pair.answer() == null)) {
                throw new IllegalArgumentException("Incomplete history snapshot");
            }
        }
    }
    public record Committed(Turn turn, String answer, long revision, int limit, boolean toolResult) {}

    private String scope(Turn t) {
        return t.actor().userId() + ":" + t.actor().role() + ":" + t.conversationId();
    }

    private <T> T read(String json, Class<T> type) {
        if (json == null) return null;
        try { return mapper.readValue(json, type); }
        catch (JsonProcessingException invalid) { return null; }
    }

    long revision(Turn t) {
        return jdbc.queryForObject("select memory_revision from chat_conversations where id=? and user_id=?",
                Long.class, t.conversationId(), t.actor().userId());
    }

    List<Pair> history(Turn t, long revision, int limit, Supplier<List<Pair>> loader) {
        var cache = caches.getIfAvailable();
        if (cache == null || t.attempt() > 1) return loader.get();
        String key = "psar:ai:history:" + scope(t) + ":" + revision;
        var hit = read(cache.get(key), Snapshot.class);
        if (hit != null) return hit.pairs().stream().limit(limit).toList();
        var rows = loader.get();
        try {
            cache.put(key, mapper.writeValueAsString(new Snapshot(rows)));
        } catch (JsonProcessingException ignored) { /* JDBC remains authoritative. */ }
        return rows;
    }

    String instructions(Turn t) {
        // The reviewed workflow is already conditional on a laptop search. Keep that
        // conditional rule stable for the whole conversation rather than changing the
        // system prefix when a user follows up with a budget or switches topics.
        return workflow.instruction();
    }

    private SessionState session(Turn t, long revision) {
        var cache = caches.getIfAvailable();
        if (cache == null) return null;
        // Read all role keys in one round trip. Old roles may be cleared, never resumed.
        String active = "psar:ai:state:" + scope(t);
        var keys = Arrays.stream(Actor.Role.values())
                .map(role -> "psar:ai:state:" + t.actor().userId() + ":" + role + ":" + t.conversationId())
                .toList();
        var values = cache.getSessions(keys);
        SessionState current = null;
        for (int i = 0; i < values.size(); i++) {
            String raw = values.get(i);
            if (raw == null) continue;
            var prior = read(raw, SessionState.class);
            if (prior != null && prior.revision() > revision) continue;
            if (keys.get(i).equals(active) && prior != null && prior.revision() == revision
                    && workflow.version().equals(prior.workflowVersion())) {
                current = prior;
            } else {
                cache.replace(keys.get(i), raw, null);
            }
        }
        return current;
    }

    String context(Turn t, long revision) {
        if (t.attempt() > 1) return "";
        String state = "";
        var prior = session(t, revision);
        var next = SessionState.advance(prior, workflow, t.input(), revision + 1, t.clientMessageId());
        if (next != null) state = next.description();
        else if (SessionState.amount(t.input().text())) state = "No active search. Ask what the amount is for.";
        if (prior == null && t.actor().allows(Actor.Capability.PURCHASE_PROPOSAL) && hasPendingProposal(t)) {
            state += "\nA purchase proposal awaits explicit confirmation. No purchase was executed by this turn.";
        }
        var policy = policies.getIfAvailable();
        return state + (policy == null ? "" : policy.recall(t));
    }

    private boolean hasPendingProposal(Turn t) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select 1 from ai_pending_actions
                    where conversation_id=? and user_id=? and action_type='CREATE_PURCHASE_ORDER'
                      and status='WAITING' and expires_at>current_timestamp)
                """, Boolean.class, t.conversationId(), t.actor().userId()));
    }

    @TransactionalEventListener
    public void committed(Committed event) {
        var cache = caches.getIfAvailable();
        if (cache == null) return;
        var t = event.turn();
        String prefix = "psar:ai:history:" + scope(t) + ":";
        String previous = prefix + (event.revision() - 1);
        var snapshot = read(cache.get(previous), Snapshot.class);
        cache.delete(previous);
        if (revision(t) != event.revision()) return;
        try {
            if (!event.toolResult() && snapshot != null && t.attempt() == 1) {
                var pairs = new java.util.ArrayList<Pair>();
                pairs.add(new Pair(t.input().text(), event.answer()));
                pairs.addAll(snapshot.pairs().stream().limit(Math.max(0, event.limit() - 1)).toList());
                cache.put(prefix + event.revision(), mapper.writeValueAsString(new Snapshot(pairs)));
            }
            var key = "psar:ai:state:" + scope(t);
            String previousState = cache.get(key);
            var prior = read(previousState, SessionState.class);
            if (prior != null && prior.revision() >= event.revision()) return;
            var next = !event.toolResult() && t.attempt() == 1 ? SessionState.advance(prior, workflow, t.input(),
                    event.revision(), t.clientMessageId()) : null;
            if (next != null || previousState != null) {
                cache.replace(key, previousState, next == null ? null : mapper.writeValueAsString(next));
            }
        } catch (JsonProcessingException ignored) { /* Missing state asks for fresh input. */ }
    }
}
