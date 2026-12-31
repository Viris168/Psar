package com.psar.ai.service.memory;

import com.psar.ai.config.AiProperties;
import com.psar.ai.service.chat.ConversationService.Turn;
import com.psar.ai.service.tool.Actor;
import com.psar.messaging.outbox.OutboxPublisher;
import com.psar.messaging.outbox.OutboxRelay;
import com.psar.support.IntegrationTest;
import com.psar.support.RabbitTestConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import org.springframework.amqp.core.AmqpAdmin;
import org.testcontainers.containers.RabbitMQContainer;

import java.time.Clock;
import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@Import(RabbitTestConfiguration.class)
@TestPropertySource(properties = {"app.messaging.enabled=true","app.ai.memory.listener-enabled=false"})
class EpisodeDeliveryTest extends IntegrationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired RabbitTemplate rabbit;
    @Autowired RabbitMQContainer broker;
    @Autowired AmqpAdmin admin;
    @Autowired OutboxRelay relay;
    @Autowired OutboxPublisher outbox;
    @Autowired Actor.Resolver actors;

    private Turn source(String text) {
        long user = jdbc.queryForObject("""
                insert into users(email,password_hash,role) values (?,'fixture','CUSTOMER') returning id
                """,Long.class,UUID.randomUUID()+"@psar.test");
        UUID chat = jdbc.queryForObject("insert into chat_conversations(user_id) values (?) returning id",UUID.class,user);
        UUID client = UUID.randomUUID();
        UUID reply = jdbc.queryForObject("""
                insert into chat_messages(conversation_id,client_message_id,role,actor_role,language,status)
                values (?,?,'ASSISTANT','CUSTOMER','km','COMPLETED') returning id
                """,UUID.class,chat,client);
        jdbc.update("""
                insert into ai_memory_consent(user_id,enabled,revision,expires_at)
                values (?,true,1,now()+interval '1 day')
                """,user);
        return new Turn(actors.requireActive(user),chat,client,reply,1,new ChatMemory.Input("",text,8192,"km"));
    }

    private String vector(String firstTwo) {
        return "["+firstTwo+",0".repeat(766)+"]";
    }

    @Test
    void deliveryIsScopedIdempotentAndRevocable() throws Exception {
        var stores = mock(MemoryStores.class);
        when(stores.episodesEnabled()).thenReturn(true);
        when(stores.model()).thenReturn("model-a");
        when(stores.vector("Searched for a laptop for Java development")).thenReturn(vector("0.8,0.6"));
        when(stores.vector("Searched for a laptop")).thenReturn(vector("1,0"));
        var ai = mock(AiProperties.class);
        when(ai.enabled()).thenReturn(true);
        var policy = new MemoryPolicyService(jdbc,objectMapper,Clock.systemUTC(),event -> {},actors,outbox,stores,ai);
        ReflectionTestUtils.setField(policy,"enabled",true);
        ReflectionTestUtils.setField(policy,"messaging",true);
        ReflectionTestUtils.setField(policy,"threshold",0.75);
        var worker = new MemoryWorker(jdbc,stores,policy,actors,objectMapper);
        var owner = source("កុំព្យូទ័រយួរដៃ Java private details");
        var other = source("laptop");
        tx.executeWithoutResult(status -> {
            policy.recordCompletedTurn(owner);
            policy.recordCompletedTurn(other);
        });
        relay.run();
        for (int i=0; i<2; i++) {
            var message = rabbit.receive("q.ai.memory",5000);
            assertThat(message).isNotNull();
            worker.receive(message);
            worker.receive(message);
        }
        verify(stores,times(1)).vector("Searched for a laptop for Java development");
        var query = new Turn(owner.actor(),owner.conversationId(),UUID.randomUUID(),UUID.randomUUID(),1,
                new ChatMemory.Input("","portable computer",8192,"en"));
        assertThat(policy.recall(query)).isEqualTo("\nPrior search: Searched for a laptop for Java development");
        when(stores.model()).thenReturn("model-b");
        assertThat(policy.recall(query)).isEmpty();
        long job = jdbc.queryForObject("""
                select j.id from ai_memory_jobs j join ai_memory_items i on i.id=j.item_id where i.source_id=?
                """,Long.class,owner.replyId());
        worker.process(job);
        assertThat(policy.recall(query)).contains("Java development");
        when(stores.vector("Searched for a laptop")).thenReturn(vector("-1,0"));
        assertThat(policy.recall(query)).isEmpty();
        var delayed = source("portable computer");
        tx.executeWithoutResult(status -> policy.recordCompletedTurn(delayed));
        try {
            assertThat(broker.execInContainer("rabbitmqctl","stop_app").getExitCode()).isZero();
            relay.run();
            assertThat(jdbc.queryForObject("""
                    select count(*) from outbox_events where aggregate_type='MemoryJob' and status='PENDING'
                    """, Long.class)).isOne();
            tx.executeWithoutResult(status -> policy.forgetAll(delayed.actor().userId()));
        } finally {
            assertThat(broker.execInContainer("rabbitmqctl","start_app").getExitCode()).isZero();
        }
        org.awaitility.Awaitility.await().atMost(Duration.ofSeconds(15)).ignoreExceptions()
                .until(() -> admin.getQueueInfo("q.ai.memory") != null);
        clock.advance(Duration.ofSeconds(6));
        relay.run();
        var late = rabbit.receive("q.ai.memory",5000);
        assertThat(late).isNotNull();
        worker.receive(late);
        assertThat(jdbc.queryForObject("select count(*) from ai_episodic_memories where user_id=?",
                Long.class,delayed.actor().userId())).isZero();
        tx.executeWithoutResult(status -> policy.forgetAll(owner.actor().userId()));
        worker.process(job);
        jdbc.update("delete from chat_messages where id=?",other.replyId());
        assertThat(jdbc.queryForObject("select count(*) from ai_episodic_memories where user_id in (?,?)",
                Long.class,owner.actor().userId(),other.actor().userId())).isZero();
        assertThat(jdbc.queryForObject("select deleted and value_text is null from ai_memory_items where user_id=?",
                Boolean.class,other.actor().userId())).isTrue();
    }
}
