package com.psar.ai.service.memory;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.psar.ai.service.tool.Actor;
import com.psar.messaging.event.EventEnvelope;
import com.psar.messaging.event.Route;
import lombok.RequiredArgsConstructor;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.UUID;

@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name="app.messaging.enabled", havingValue="true")
public class MemoryWorker {
    private final JdbcTemplate jdbc;
    private final MemoryStores stores;
    private final MemoryPolicyService policy;
    private final Actor.Resolver actors;
    private final ObjectMapper mapper;

    private record Job(UUID item, long user, String role, String value, long revision, boolean eligible) {}

    @RabbitListener(queues="q.ai.memory", autoStartup="${app.ai.memory.listener-enabled:true}")
    public void receive(Message message) throws IOException {
        var event = mapper.readValue(message.getBody(), EventEnvelope.class);
        if (!Route.MEMORY_EXTRACT.key().equals(event.routingKey())
                || !event.routingKey().equals(message.getMessageProperties().getReceivedRoutingKey()))
            throw new IllegalArgumentException("Unexpected memory event");
        process(event.aggregateId());
    }

    public void process(long jobId) {
        var jobs = jdbc.query("""
                select i.*, (c.enabled and c.revision=i.consent_revision and c.expires_at>now()
                  and i.expires_at>now() and m.status='COMPLETED' and m.role='ASSISTANT'
                  and m.actor_role=i.actor_role and h.user_id=i.user_id) as eligible
                from ai_memory_jobs j join ai_memory_items i on i.id=j.item_id and i.revision=j.revision
                left join ai_memory_consent c on c.user_id=i.user_id
                left join chat_messages m on m.id=i.source_id
                left join chat_conversations h on h.id=m.conversation_id
                where j.id=? and i.kind='EPISODE' and not i.deleted
                """, (r,n) -> new Job(r.getObject("id",UUID.class),r.getLong("user_id"),r.getString("actor_role"),
                r.getString("value_text"),r.getLong("revision"),r.getBoolean("eligible")),jobId);
        if (jobs.isEmpty()) return;
        Job j = jobs.getFirst();
        if (!policy.available() || !stores.episodesEnabled() || !j.eligible()
                || !actors.requireActive(j.user()).role().name().equals(j.role())) return;
        String vector = stores.vector(j.value());
        // Recheck the source and revision after embedding, before publishing the vector.
        jdbc.update("""
                insert into ai_episodic_memories(id,user_id,conversation_id,source_id,actor_role,event_type,
                    summary,embedding_model,embedding,consent_revision,revision,expires_at)
                select i.id,i.user_id,m.conversation_id,i.source_id,i.actor_role,'PRODUCT_SEARCH',
                    i.value_text,?,cast(? as vector),i.consent_revision,i.revision,i.expires_at
                from ai_memory_items i join chat_messages m on m.id=i.source_id
                join ai_memory_consent c on c.user_id=i.user_id and c.revision=i.consent_revision
                where i.id=? and i.revision=? and not i.deleted and c.enabled and m.status='COMPLETED'
                  and i.expires_at>now() and c.expires_at>now()
                on conflict(id) do nothing
                """,stores.model(),vector,j.item(),j.revision());
    }
}
