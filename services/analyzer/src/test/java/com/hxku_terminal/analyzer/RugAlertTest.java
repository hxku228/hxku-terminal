package com.hxku_terminal.analyzer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.mockito.Mockito.mock;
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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:rug-alert;MODE=PostgreSQL",
    "spring.datasource.username=sa",
    "spring.datasource.password=",
    "analyzer.kafka-enabled=false",
    "analyzer.rug-alert-threshold=20"
})
@ActiveProfiles("demo")
class RugAlertTest {
    private static final String MINT = "BSBkEGZfkitKTHVaC8VvCJ37Fj5r7XjssBeesic6mjwZ";
    private static final String POOL = "8P5BGPTwLDJC55Tua37C7yQiVM6WVXJw3LDetTjeAaxa";
    private static final Instant TIME = Instant.parse("2026-11-11T12:00:00Z");

    @Autowired AnalysisStore store;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;
    @Autowired TransactionTemplate transaction;
    @MockitoBean JwtDecoder decoder;

    @Test
    void publishesOncePerHighRiskPeriodAndRetriesTheSameMessage() throws Exception {
        store.process(liquidity(0, 30000));
        assertEquals(0, countPending());

        var firstCrossing = liquidity(2, 4000);
        store.process(firstCrossing);
        store.process(firstCrossing);
        store.process(liquidity(1, 30000));
        store.process(liquidity(3, 2000));
        assertEquals(1, countPending());

        String message = jdbc.queryForObject("SELECT message FROM event_outbox", String.class);
        var alert = mapper.readTree(message);
        assertEquals(firstCrossing.correlationId().toString(), alert.path("correlationId").asText());
        assertEquals(RugAlertOutbox.TOPIC, alert.path("eventType").asText());
        assertEquals(MINT, alert.at("/payload/mint").asText());
        assertEquals(20, alert.at("/payload/riskScore").asInt());
        assertEquals("LOW_LIQUIDITY", alert.at("/payload/riskFlags/0").asText());

        @SuppressWarnings("unchecked")
        KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
        when(kafka.send(RugAlertOutbox.TOPIC, MINT, message))
            .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("Broker unavailable")))
            .thenReturn(CompletableFuture.completedFuture(null));
        var publisher = new OutboxPublisher(jdbc, kafka, transaction);
        publisher.publishPending();
        assertEquals(1, countPending());
        publisher.publishPending();
        assertEquals(0, countPending());
        verify(kafka, times(2)).send(RugAlertOutbox.TOPIC, MINT, message);

        store.process(liquidity(4, 30000));
        store.process(liquidity(5, 4000));
        assertEquals(1, countPending());
        String nextMessage = jdbc.queryForObject("SELECT message FROM event_outbox WHERE published_at IS NULL", String.class);
        assertNotEquals(alert.path("eventId").asText(), mapper.readTree(nextMessage).path("eventId").asText());
    }

    private int countPending() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM event_outbox WHERE published_at IS NULL", Integer.class);
    }

    private static MarketEvent liquidity(long seconds, int usd) {
        return new MarketEvent(UUID.randomUUID(), UUID.randomUUID(), MINT, POOL,
            TIME.plusSeconds(seconds), true, BigDecimal.valueOf(usd));
    }
}
