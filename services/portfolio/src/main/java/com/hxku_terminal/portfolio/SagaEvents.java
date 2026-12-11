package com.hxku_terminal.portfolio;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
@Profile("demo")
class SagaEvents {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    SagaEvents(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    ObjectNode body() {
        return mapper.createObjectNode();
    }

    static String text(JsonNode body, String field) {
        var value = body.path(field);
        if (!value.isTextual() || value.asText().isBlank()) {
            throw new IllegalArgumentException("Expected string: " + field);
        }
        return value.asText();
    }

    static UUID id(JsonNode body, String field) {
        return UUID.fromString(text(body, field));
    }

    Envelope parse(ConsumerRecord<String, String> message) {
        try {
            JsonNode json = read(message.value());
            String type = text(json, "eventType");
            if (!type.equals(message.topic()) || json.path("schemaVersion").asInt(-1) != 1
                    || !json.path("payload").isObject()) {
                throw new IllegalArgumentException("Invalid event envelope");
            }
            Instant.parse(text(json, "occurredAt"));
            return new Envelope(id(json, "eventId"), id(json, "correlationId"), type, json.path("payload"));
        } catch (RuntimeException error) {
            throw new InvalidEvent("Cannot read " + message.topic(), error);
        }
    }

    JsonNode read(String json) {
        try {
            return mapper.reader().with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).readTree(json);
        } catch (JsonProcessingException error) {
            throw new IllegalArgumentException("Invalid JSON", error);
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueue(String topic, String key, UUID correlationId, JsonNode payload) {
        var event = body();
        event.put("eventId", UUID.randomUUID().toString());
        event.put("eventType", topic);
        event.put("schemaVersion", 1);
        event.put("occurredAt", Instant.now().toString());
        event.put("correlationId", correlationId.toString());
        event.set("payload", payload);
        jdbc.update("INSERT INTO event_outbox (topic, message_key, message) VALUES (?, ?, ?)",
            topic, key, event.toString());
    }

    record Envelope(UUID eventId, UUID correlationId, String type, JsonNode payload) {}

    static class InvalidEvent extends RuntimeException {
        InvalidEvent(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
