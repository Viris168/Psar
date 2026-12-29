package com.psar.ai.service.memory;

import redis.clients.jedis.Jedis;
import java.util.List;

public interface MemoryCache {
    int TTL = 1800;
    String get(String key);
    List<String> getSessions(List<String> keys);
    void put(String key, String value);
    /** Compare and set. A null replacement removes only the expected value. */
    boolean replace(String key, String previous, String value);
    void delete(String key);

    /** Short timeouts, one connection per operation. A cache failure is a miss. */
    final class Redis implements MemoryCache {
        private final String host;
        private final int port;

        public Redis(String host, int port) {
            this.host = host;
            this.port = port;
        }

        private <T> T execute(java.util.function.Function<Jedis,T> operation, T fallback) {
            try (var redis = new Jedis(host, port, 200)) {
                return operation.apply(redis);
            } catch (redis.clients.jedis.exceptions.JedisException unavailable) {
                return fallback;
            }
        }

        public String get(String key) { return execute(r -> r.get(key), null); }
        public List<String> getSessions(List<String> keys) {
            return execute(r -> r.mget(keys.toArray(String[]::new)), List.of());
        }
        public void put(String key, String value) { execute(r -> r.setex(key, TTL, value), null); }
        public void delete(String key) { execute(r -> r.del(key), null); }
        public boolean replace(String key, String previous, String value) {
            String script = """
                    local current = redis.call('GET',KEYS[1]) or ''
                    if current ~= ARGV[1] then return 0 end
                    if ARGV[2] == '' then
                        redis.call('DEL',KEYS[1])
                    else
                        redis.call('SETEX',KEYS[1],ARGV[3],ARGV[2])
                    end
                    return 1
                    """;
            return execute(r -> Long.valueOf(1).equals(r.eval(script, List.of(key),
                    List.of(previous == null ? "" : previous, value == null ? "" : value, String.valueOf(TTL)))), false);
        }
    }
}
