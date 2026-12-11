package com.hxku_terminal.analyzer;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
class RugAlertOutbox {
    static final String TOPIC = "analysis.rug.detected";

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    RugAlertOutbox(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueue(MarketEvent source, RiskScoring.Evaluation risk) {
        var payload = new Payload(source.mint(), risk.score(), risk.flags());
        var event = new Event(UUID.randomUUID(), TOPIC, 1, Instant.now(), source.correlationId(), payload);
        try {
            jdbc.update("INSERT INTO event_outbox (topic, message_key, message) VALUES (?, ?, ?)",
                TOPIC, source.mint(), mapper.writeValueAsString(event));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Cannot serialize rug alert", exception);
        }
    }

    private record Event(UUID eventId, String eventType, int schemaVersion, Instant occurredAt,
                         UUID correlationId, Payload payload) {}
    private record Payload(String mint, int riskScore, List<String> riskFlags) {}
}
