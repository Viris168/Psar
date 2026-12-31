package com.psar.ai.service.memory;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.psar.ai.service.chat.ConversationService.Turn;
import com.psar.ai.service.tool.Actor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class M4CacheTimeoutTest {
    @Test
    @Timeout(10)
    void stalledRedis_readsDurableHistoryAndRejectsSessionWrite() throws Exception {
        // Accept locally, stall beyond the configured timeout, then drop each connection.
        try (var stalled = new ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))) {
            Thread.startVirtualThread(() -> {
                while (!stalled.isClosed()) {
                    try (var connection = stalled.accept()) {
                        Thread.sleep(350);
                    } catch (IOException closed) {
                        break;
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            });
            var cache = new MemoryCache.Redis("127.0.0.1", stalled.getLocalPort());
            var beans = new StaticListableBeanFactory();
            beans.addBean("cache", cache);
            var manager = new MemoryManager(beans.getBeanProvider(MemoryCache.class),
                    beans.getBeanProvider(MemoryPolicyService.class), null, new ObjectMapper(), "product-search-v2");
            var turn = new Turn(new Actor(1, Actor.Role.CUSTOMER), UUID.randomUUID(), UUID.randomUUID(),
                    UUID.randomUUID(), 1, null);
            var history = List.of(new ChatMemory.Pair("សមាជិកភាពរបស់ខ្ញុំ", "Active membership"));
            assertThat(manager.history(turn, 1, 6, () -> history)).isEqualTo(history);
            assertThat(cache.getSessions(List.of("synthetic"))).isEmpty();
            assertThat(cache.replace("synthetic", null, "pending")).isFalse();
        }
    }
}
