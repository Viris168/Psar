package com.psar.ai.service.memory;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import redis.clients.jedis.Jedis;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

class SessionRedisTest {
    @Test
    void onlyOneTabWinsAndExpiryRejectsLateUpdates() throws Exception {
        try (var redis = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379)) {
            redis.start();
            var cache = new MemoryCache.Redis(redis.getHost(),redis.getMappedPort(6379));
            var workflow = Workflow.load();
            var mapper = new ObjectMapper();
            var waiting = SessionState.advance(null,workflow,
                    new ChatMemory.Input("","Java laptop",8192,"en"),1,UUID.randomUUID());
            String initial = mapper.writeValueAsString(waiting);
            String key = "psar:ai:state:1:CUSTOMER:" + UUID.randomUUID();
            String staff = key.replace("CUSTOMER","STAFF");
            assertThat(cache.replace(key,null,initial)).isTrue();
            assertThat(cache.getSessions(List.of(key,staff))).containsExactly(initial,null);
            try (var admin = new Jedis(redis.getHost(),redis.getMappedPort(6379));
                 var pool = Executors.newFixedThreadPool(2)) {
                assertThat(admin.ttl(key)).isBetween(1790L,1800L);
                admin.expire(key,60);
                var start = new CountDownLatch(1);
                var results = List.of("800","900").stream().map(amount -> pool.submit(() -> {
                    var state = SessionState.advance(waiting,workflow,
                            new ChatMemory.Input("",amount,8192,"en"),2,UUID.randomUUID());
                    start.await();
                    return cache.replace(key,initial,mapper.writeValueAsString(state));
                })).toList();
                start.countDown();
                assertThat(Arrays.asList(results.get(0).get(),results.get(1).get()))
                        .containsExactlyInAnyOrder(true,false);
                String winner = cache.get(key);
                assertThat(mapper.readValue(winner,SessionState.class).revision()).isEqualTo(2);
                assertThat(admin.ttl(key)).isBetween(1790L,1800L);
                assertThat(cache.replace(key,initial,null)).isFalse();
                admin.pexpire(key,50);
                await().atMost(Duration.ofSeconds(3)).until(() -> !admin.exists(key));
                assertThat(cache.replace(key,winner,initial)).isFalse();
                assertThat(cache.replace(key,null,initial)).isTrue();
                assertThat(cache.replace(key,initial,null)).isTrue();
                assertThat(admin.exists(key)).isFalse();
            }
        }
    }
}
