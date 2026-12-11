package com.hxku_terminal.marketdata;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
class MarketDataEvents {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    MarketDataEvents(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void tokenDiscovered(UUID correlationId, String mint, String poolAddress, Instant discoveredAt) {
        enqueue("md.token.discovered", mint, correlationId, new TokenDiscovered(mint, poolAddress, discoveredAt));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void priceObserved(UUID correlationId, String mint, BigDecimal priceUsd, Instant observedAt) {
        enqueue("md.price.tick", mint, correlationId, new PriceTick(mint, priceUsd, observedAt));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void liquidityChanged(UUID correlationId, String mint, String poolAddress,
                                 BigDecimal liquidityUsd, Instant observedAt) {
        enqueue("md.liquidity.changed", mint, correlationId, new LiquidityChanged(mint, poolAddress, liquidityUsd, observedAt));
    }

    private void enqueue(String topic, String mint, UUID correlationId, Object payload) {
        var event = new Event(UUID.randomUUID(), topic, 1, Instant.now(), correlationId, payload);
        try {
            jdbc.update("INSERT INTO event_outbox (topic, message_key, message) VALUES (?, ?, ?)",
                topic, mint, mapper.writeValueAsString(event));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Cannot serialize market-data event " + topic, exception);
        }
    }

    private record Event(UUID eventId, String eventType, int schemaVersion, Instant occurredAt,
                         UUID correlationId, Object payload) {}
    private record TokenDiscovered(String mint, String poolAddress, Instant discoveredAt) {}
    private record PriceTick(String mint, BigDecimal priceUsd, Instant observedAt) {}
    private record LiquidityChanged(String mint, String poolAddress, BigDecimal liquidityUsd, Instant observedAt) {}
}
