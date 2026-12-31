package com.psar.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.psar.ai.config.AiProperties;
import com.psar.ai.service.chat.ConversationService.Turn;
import com.psar.ai.service.memory.*;
import com.psar.ai.service.tool.Actor;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.Message;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import redis.clients.jedis.Jedis;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.*;

class HistoryCacheTest {
    private final UUID chat = UUID.randomUUID();
    private final UUID reply = UUID.randomUUID();
    private final UUID request = UUID.randomUUID();
    private long owner;
    private JdbcTemplate jdbc;
    private ChatMemory memory;
    private MemoryCache cache;
    private String key;

    private void connectCache() {
        var beans = new StaticListableBeanFactory();
        beans.addBean("cache", cache);
        var manager = new MemoryManager(beans.getBeanProvider(MemoryCache.class),
                beans.getBeanProvider(MemoryPolicyService.class), jdbc, new ObjectMapper(), "product-search-v2");
        var settings = mock(AiProperties.class);
        when(settings.memoryTurns()).thenReturn(6);
        memory = new ChatMemory(jdbc, settings, manager);
    }

    private void prepare() {
        connectCache();
        key = "psar:ai:history:" + owner + ":CUSTOMER:" + chat + ":0";
        jdbc.update("insert into chat_conversations(id,user_id) values (?,?)",chat,owner);
        for (int i = 1; i <= 10; i++) {
            var client = UUID.randomUUID();
            String role = i == 9 ? "STAFF" : "CUSTOMER";
            message(UUID.randomUUID(),client,role,"USER","COMPLETED","q"+i);
            message(UUID.randomUUID(),client,role,"ASSISTANT",i == 10 ? "INTERRUPTED" : "COMPLETED","a"+i);
        }
        message(UUID.randomUUID(),request,"CUSTOMER","USER","COMPLETED","next");
        message(reply,request,"CUSTOMER","ASSISTANT","STREAMING","");
    }

    private void message(UUID id, UUID client, String actor, String role, String status, String content) {
        jdbc.update("""
                insert into chat_messages(id,conversation_id,client_message_id,actor_role,role,status,language,content)
                values (?,?,?,?,?,?,'en',?)
                """,id,chat,client,actor,role,status,content);
    }

    private List<String> prompt(long user, Actor.Role role) {
        var turn = new Turn(new Actor(user,role),chat,request,reply,1,new ChatMemory.Input("system","next",8192,"en"));
        return memory.prompt(turn).stream().map(Message::getText).toList();
    }

    private void verifyCustomer() {
        verifyPrompt(prompt(owner,Actor.Role.CUSTOMER),"q3","a3","q4","a4","q5","a5",
                "q6","a6","q7","a7","q8","a8","next");
    }

    private static void verifyPrompt(List<String> prompt, String... history) {
        assertThat(prompt.getFirst()).startsWith("system\nFor laptop searches");
        assertThat(prompt.subList(1,prompt.size())).containsExactly(history);
    }

    private void verifyScopeAndFallback() {
        assertThat(cache.get(key)).isNull();
        verifyCustomer();
        String snapshot = cache.get(key);
        assertThat(snapshot).contains("q3","a8").doesNotContain("q2","a9","a10");
        verifyCustomer();
        verifyPrompt(prompt(owner,Actor.Role.STAFF),"q9","a9","next");
        assertThatThrownBy(() -> prompt(owner+1,Actor.Role.CUSTOMER))
                .isInstanceOf(EmptyResultDataAccessException.class);
        cache.delete(key);
        verifyCustomer();
        assertThat(cache.get(key)).isEqualTo(snapshot);
        cache.put(key, "{\"pairs\":[null]}");
        verifyCustomer();
        assertThat(cache.get(key)).isEqualTo(snapshot);
    }

    @Test
    void offlineHistory() throws Exception {
        jdbc = new ChatControllerTest.Database().jdbc(new DriverManagerDataSource(
                "jdbc:h2:mem:"+chat+";MODE=PostgreSQL;DB_CLOSE_DELAY=-1;NON_KEYWORDS=POSITION"));
        owner = 1;
        var values = new HashMap<String,String>();
        cache = mock(MemoryCache.class);
        when(cache.get(anyString())).thenAnswer(i -> values.get(i.getArgument(0)));
        doAnswer(i -> values.put(i.getArgument(0),i.getArgument(1))).when(cache).put(anyString(),anyString());
        doAnswer(i -> values.remove(i.getArgument(0))).when(cache).delete(anyString());
        prepare();
        verifyScopeAndFallback();
        // Port zero cannot host a listening Redis server. Exercise the real Jedis failure path.
        var restored = cache;
        cache = new MemoryCache.Redis("127.0.0.1",0);
        connectCache();
        verifyCustomer();
        cache = restored;
        connectCache();
        values.clear();
        verifyCustomer();
        assertThat(values).containsKey(key);
        jdbc.update("update chat_conversations set memory_floor=100,memory_revision=1 where id=?",chat);
        verifyPrompt(prompt(owner,Actor.Role.CUSTOMER),"next");
    }

    @Test
    void liveRedisAndPostgres() throws Exception {
        try (var pg = new PostgreSQLContainer<>(DockerImageName.parse("pgvector/pgvector:pg16")
                     .asCompatibleSubstituteFor("postgres"));
             var redis = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379)
                     .withCommand("redis-server","--maxmemory-policy","allkeys-lru")) {
            pg.start();
            redis.start();
            var db = new DriverManagerDataSource(pg.getJdbcUrl(),pg.getUsername(),pg.getPassword());
            Flyway.configure().dataSource(db).load().migrate();
            jdbc = new JdbcTemplate(db);
            owner = jdbc.queryForObject("""
                    insert into users(email,password_hash,role) values ('cache@psar.test','fixture','CUSTOMER') returning id
                    """,Long.class);
            cache = new MemoryCache.Redis(redis.getHost(),redis.getMappedPort(6379));
            prepare();
            verifyScopeAndFallback();
            try (var admin = new Jedis(redis.getHost(),redis.getMappedPort(6379),5000)) {
                assertThat(admin.ttl(key)).isBetween(1790L,1800L);
                admin.pexpire(key,50);
                await().atMost(Duration.ofSeconds(3)).until(() -> !admin.exists(key));
                verifyCustomer();
                assertThat(admin.exists(key)).isTrue();

                // Force actual LRU eviction on the disposable container.
                admin.configSet("maxmemory","1");
                await().atMost(Duration.ofSeconds(3)).until(() -> !admin.exists(key));
                admin.configSet("maxmemory","0");
                verifyCustomer();
                assertThat(admin.exists(key)).isTrue();

                // Pause all Redis commands longer than the adapter's 200 ms timeout.
                admin.del(key);
                var pause = redis.execInContainer("redis-cli","CLIENT","PAUSE","2500","ALL");
                assertThat(pause.getStdout().trim()).isEqualTo("OK");
                org.junit.jupiter.api.Assertions.assertTimeout(Duration.ofSeconds(2),this::verifyCustomer);
                assertThat(admin.ping()).isEqualTo("PONG");
                admin.del(key);
                verifyCustomer();
                assertThat(admin.exists(key)).isTrue();

                jdbc.update("delete from chat_messages where conversation_id=? and content='a8'",chat);
                assertThat(prompt(owner,Actor.Role.CUSTOMER)).doesNotContain("q8","a8").contains("q2","a2");
            }
        }
    }
}
