package com.hxku_terminal.marketdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:outbox;MODE=PostgreSQL",
    "spring.datasource.username=sa",
    "spring.datasource.password=",
    "market-data.outbox.enabled=false"
})
class OutboxTest {
    private static final String MINT = "11111111111111111111111111111111";
    private static final String TOPIC = "md.price.tick";
    private static final Instant OBSERVED_AT = Instant.parse("2026-11-11T12:00:00Z");

    @Autowired MarketDataEvents events;
    @Autowired TransactionTemplate transaction;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;
    @MockitoBean KafkaTemplate<String, String> kafka;
    @MockitoBean JwtDecoder decoder;

    @Test
    void rollbackDiscardsEvent() {
        transaction.executeWithoutResult(status -> {
            events.priceObserved(UUID.randomUUID(), MINT, BigDecimal.ONE, OBSERVED_AT);
            status.setRollbackOnly();
        });
        assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM event_outbox WHERE published_at IS NULL", Long.class));
    }

    @Test
    void failedSendRemainsPendingAndRetryUsesSameMessage() throws Exception {
        UUID correlationId = UUID.randomUUID();
        transaction.executeWithoutResult(status ->
            events.priceObserved(correlationId, MINT, BigDecimal.ONE, OBSERVED_AT));
        String message = jdbc.queryForObject("SELECT message FROM event_outbox WHERE published_at IS NULL", String.class);
        var json = mapper.readTree(message);
        assertEquals(correlationId.toString(), json.path("correlationId").asText());
        assertEquals(OBSERVED_AT.toString(), json.at("/payload/observedAt").asText());
        UUID.fromString(json.path("eventId").asText());

        when(kafka.send(TOPIC, MINT, message))
            .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("Broker unavailable")))
            .thenReturn(CompletableFuture.completedFuture(null));
        var publisher = new OutboxPublisher(jdbc, kafka, transaction);
        publisher.publishPending();
        assertEquals(1L, jdbc.queryForObject("SELECT COUNT(*) FROM event_outbox WHERE published_at IS NULL", Long.class));

        publisher.publishPending();
        assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM event_outbox WHERE published_at IS NULL", Long.class));
        verify(kafka, times(2)).send(TOPIC, MINT, message);
    }
}
