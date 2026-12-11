package com.hxku_terminal.analyzer;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
@ConditionalOnProperty(name = "analyzer.kafka-enabled", havingValue = "true", matchIfMissing = true)
class OutboxPublisher {
    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);
    private final JdbcTemplate jdbc;
    private final KafkaTemplate<String, String> kafka;
    private final TransactionTemplate transaction;

    OutboxPublisher(JdbcTemplate jdbc, KafkaTemplate<String, String> kafka, TransactionTemplate transaction) {
        this.jdbc = jdbc;
        this.kafka = kafka;
        this.transaction = transaction;
    }

    @Scheduled(fixedDelay = 2000)
    void publishPending() {
        // A failed send stops this pass. The next pass retries the saved message.
        for (int sent = 0; sent < 10; sent++) {
            if (!Boolean.TRUE.equals(transaction.execute(status -> publishNext()))) {
                return;
            }
        }
    }

    private boolean publishNext() {
        var pending = jdbc.query("""
            SELECT id, topic, message_key, message
            FROM event_outbox
            WHERE published_at IS NULL
            ORDER BY id LIMIT 1 FOR UPDATE
            """, (row, index) -> new Message(row.getLong("id"), row.getString("topic"),
                row.getString("message_key"), row.getString("message")));
        if (pending.isEmpty()) {
            return false;
        }
        var message = pending.get(0);
        try {
            kafka.send(message.topic(), message.key(), message.body()).get(12, TimeUnit.SECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return false;
        } catch (ExecutionException | TimeoutException | org.springframework.kafka.KafkaException exception) {
            log.warn("Kafka send failed for outbox row {} on {}: {}", message.id(), message.topic(), exception.toString());
            return false;
        }
        jdbc.update("UPDATE event_outbox SET published_at = CURRENT_TIMESTAMP WHERE id = ?", message.id());
        return true;
    }

    private record Message(long id, String topic, String key, String body) {}
}
