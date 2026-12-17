package com.hxku_terminal.marketdata;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

@Component
public class MarketDataCache {
    private static final Logger log = LoggerFactory.getLogger(MarketDataCache.class);
    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;
    private final Duration ttl;

    public MarketDataCache(StringRedisTemplate redis, ObjectMapper mapper,
                           @Value("${market-data.cache.ttl:10s}") Duration ttl) {
        if (ttl.isZero() || ttl.isNegative()) throw new IllegalArgumentException("Cache TTL must be positive");
        this.redis = redis;
        this.mapper = mapper;
        this.ttl = ttl;
    }

    static String key(String mint) { return "market-data:token:v1:" + mint; }

    public Optional<MarketData> get(String mint) {
        try {
            String json = redis.opsForValue().get(key(mint));
            if (json == null) return Optional.empty();
            var token = mapper.readValue(json, MarketData.class);
            if (token == null || !mint.equals(token.mint()) || token.updatedAt() == null || token.tags() == null) {
                return Optional.empty();
            }
            return Optional.of(token);
        } catch (DataAccessException | JsonProcessingException exception) {
            log.warn("Token cache read failed; falling back to database ({})", exception.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    public void put(MarketData token) {
        try {
            redis.opsForValue().set(key(token.mint()), mapper.writeValueAsString(token), ttl);
        } catch (DataAccessException | JsonProcessingException exception) {
            log.warn("Token cache write failed; returning database result ({})", exception.getClass().getSimpleName());
        }
    }
}
