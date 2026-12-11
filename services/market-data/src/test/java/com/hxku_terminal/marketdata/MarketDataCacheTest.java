package com.hxku_terminal.marketdata;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.time.*;
import java.util.*;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MarketDataCacheTest {
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    @SuppressWarnings("unchecked")
    private final ValueOperations<String,String> values = mock(ValueOperations.class);
    private final ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
    private final MarketDataCache cache = new MarketDataCache(redis, mapper, Duration.ofSeconds(10));
    private final String mint = "11111111111111111111111111111111";
    private final MarketData token = new MarketData(mint, Instant.parse("2026-11-11T12:00:00Z"),
        new BigDecimal("0.00001234"), null, null, null, List.of("meme"), "MEME");

    MarketDataCacheTest() { when(redis.opsForValue()).thenReturn(values); }

    @Test
    void cacheHitDoesNotAccessDatabase() throws Exception {
        when(values.get(MarketDataCache.key(mint))).thenReturn(mapper.writeValueAsString(token));
        var repository = mock(MarketDataRepository.class);
        assertEquals(token, new MarketDataService(repository,cache).token(mint));
        verifyNoInteractions(repository);
    }

    @Test
    void cacheMissLoadsAndStoresDatabaseResultWithTtl() throws Exception {
        var repository = mock(MarketDataRepository.class);
        when(repository.findToken(mint)).thenReturn(Optional.of(token));
        assertEquals(token, new MarketDataService(repository,cache).token(mint));
        verify(values).set(MarketDataCache.key(mint),mapper.writeValueAsString(token),Duration.ofSeconds(10));
    }

    @Test
    void redisFailureDoesNotPreventReadingDatabase() {
        when(values.get(anyString())).thenThrow(new RedisConnectionFailureException("offline"));
        doThrow(new RedisConnectionFailureException("offline")).when(values).set(anyString(),anyString(),any(Duration.class));
        var repository = mock(MarketDataRepository.class);
        when(repository.findToken(mint)).thenReturn(Optional.of(token));
        assertEquals(token, new MarketDataService(repository,cache).token(mint));
    }

    @Test
    void corruptEntryIsTreatedAsMiss() {
        when(values.get(anyString())).thenReturn("broken json");
        assertTrue(cache.get(mint).isEmpty());
    }

    @Test
    void missingTokenIsNotCached() {
        var repository = mock(MarketDataRepository.class);
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
            () -> new MarketDataService(repository,cache).token(mint));
        verify(values,never()).set(anyString(),anyString(),any(Duration.class));
    }
}
