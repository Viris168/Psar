package com.psar.ai.service.memory;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class MemoryConfiguration {
    @Bean
    @ConditionalOnProperty(name="app.ai.memory.redis-enabled", havingValue="true")
    MemoryCache cache(@Value("${app.ai.memory.redis-host}") String host,
                      @Value("${app.ai.memory.redis-port}") int port) {
        return new MemoryCache.Redis(host, port);
    }
}
