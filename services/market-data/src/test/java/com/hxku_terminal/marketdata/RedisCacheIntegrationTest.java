package com.hxku_terminal.marketdata;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="TEST_REDIS_PORT", matches="[0-9]+")
class RedisCacheIntegrationTest {
    @Test
    void storesJsonAndExpiresEntryInRealRedis() throws Exception {
        var connection = new LettuceConnectionFactory("127.0.0.1", Integer.parseInt(System.getenv("TEST_REDIS_PORT")));
        connection.afterPropertiesSet();
        var redis = new StringRedisTemplate(connection);
        String mint = UUID.randomUUID().toString();
        try {
            var cache = new MarketDataCache(redis, new ObjectMapper().registerModule(new JavaTimeModule()), Duration.ofMillis(500));
            var token = new MarketData(mint, Instant.now(), null, null, null, null, List.of("meme"), "MEME");
            cache.put(token);
            assertEquals(token, cache.get(mint).orElseThrow());
            long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
            while (cache.get(mint).isPresent() && System.nanoTime() < deadline) Thread.sleep(50);
            assertTrue(cache.get(mint).isEmpty());
        } finally {
            redis.delete(MarketDataCache.key(mint));
            connection.destroy();
        }
    }
}
