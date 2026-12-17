package com.hxku_terminal.analyzer;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "analyzer.kafka-enabled", havingValue = "true", matchIfMissing = true)
class MarketEventListener {
    static final String DISCOVERED = "md.token.discovered";
    static final String LIQUIDITY_CHANGED = "md.liquidity.changed";
    private final ObjectReader reader;
    private final AnalysisStore store;

    MarketEventListener(ObjectMapper mapper, AnalysisStore store) {
        this.reader = mapper.reader().with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
        this.store = store;
    }

    @KafkaListener(topics = {DISCOVERED, LIQUIDITY_CHANGED})
    void consume(ConsumerRecord<String, String> record) {
        store.process(parse(record));
    }

    private MarketEvent parse(ConsumerRecord<String, String> record) {
        try {
            JsonNode event = reader.readTree(record.value());
            if (!record.topic().equals(text(event, "eventType"))
                    || !event.path("schemaVersion").isIntegralNumber()
                    || !event.path("schemaVersion").canConvertToInt()
                    || event.path("schemaVersion").intValue() != 1) {
                throw new IllegalArgumentException("Invalid event type or version");
            }
            Instant.parse(text(event, "occurredAt"));
            var payload = event.path("payload");
            String mint = text(payload, "mint");
            String poolAddress = text(payload, "poolAddress");
            if (!MintAddress.isValid(mint) || !MintAddress.isValid(poolAddress) || !mint.equals(record.key())) {
                throw new IllegalArgumentException("Invalid mint, pool address or Kafka key");
            }
            boolean liquidityChanged = LIQUIDITY_CHANGED.equals(record.topic());
            var observedAt = Instant.parse(text(payload, liquidityChanged ? "observedAt" : "discoveredAt"));
            BigDecimal liquidity = null;
            if (liquidityChanged) {
                var node = payload.path("liquidityUsd");
                if (!node.isNull() && (!node.isNumber() || node.decimalValue().signum() < 0)) {
                    throw new IllegalArgumentException("Invalid liquidityUsd");
                }
                if (node.isNumber()) {
                    liquidity = node.decimalValue();
                }
            }
            return new MarketEvent(UUID.fromString(text(event, "eventId")),
                UUID.fromString(text(event, "correlationId")), mint, poolAddress, observedAt, liquidityChanged, liquidity);
        } catch (JsonProcessingException | DateTimeParseException | IllegalArgumentException exception) {
            throw new InvalidMarketEvent(exception);
        }
    }

    private static String text(JsonNode node, String field) {
        if (node == null || !node.path(field).isTextual() || node.path(field).textValue().isBlank()) {
            throw new IllegalArgumentException("Invalid " + field);
        }
        return node.path(field).textValue();
    }

    static final class InvalidMarketEvent extends RuntimeException {
        InvalidMarketEvent(Throwable cause) {
            super(cause);
        }
    }
}
