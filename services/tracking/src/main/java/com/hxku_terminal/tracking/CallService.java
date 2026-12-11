package com.hxku_terminal.tracking;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
class CallService {
    private final JdbcTemplate jdbc;
    private final TrackingClients clients;
    private final ObjectMapper mapper;
    private final TransactionTemplate transaction;

    CallService(JdbcTemplate jdbc, TrackingClients clients, ObjectMapper mapper, TransactionTemplate transaction) {
        this.jdbc = jdbc;
        this.clients = clients;
        this.mapper = mapper;
        this.transaction = transaction;
    }

    public Call publish(UUID author, UUID key, JsonNode body, String token) {
        var replay = replay(author, key, body);
        if (replay.isPresent()) {
            return replay.get();
        }
        String mint = body.path("mint").textValue();
        String text = body.path("text").textValue();
        if (!SolanaAddress.isValid(mint) || text == null || text.isEmpty()
                || text.codePointCount(0, text.length()) > 1000 || text.indexOf(0) >= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Проверьте mint и текст кола");
        }

        // Fetch the snapshot before opening the transaction. Replays work even if market-data is down.
        var market = clients.token(mint, token);
        String symbol = market.symbol() == null || market.symbol().isBlank() ? "UNKNOWN" : market.symbol();
        var call = new Call(UUID.randomUUID(), author, mint, text, symbol, market.price(),
            Instant.now().truncatedTo(ChronoUnit.MICROS));

        return transaction.execute(status -> {
            jdbc.update("""
                INSERT INTO token_calls (id, author_id, idempotency_key, request_body, mint, call_text, token_symbol, price_usd, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING
                """, call.id(), author, key, body.toString(), mint, text, symbol, call.priceUsdAtPublication(),
                call.createdAt().atOffset(ZoneOffset.UTC));
            // Return the persisted form on the first request as well as on a replay.
            return replay(author, key, body).orElseThrow();
        });
    }

    private Optional<Call> replay(UUID author, UUID key, JsonNode body) {
        return jdbc.query("SELECT * FROM token_calls WHERE author_id = ? AND idempotency_key = ?", (row, index) -> {
            JsonNode saved;
            try {
                saved = mapper.readTree(row.getString("request_body"));
            } catch (JsonProcessingException error) {
                throw new IllegalStateException("Cannot read saved call request", error);
            }
            if (!saved.equals(body)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Idempotency-Key уже использован с другим телом");
            }
            return call(row, index);
        }, author, key).stream().findFirst();
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public CallPage list(int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Некорректные параметры пагинации");
        }
        long total = jdbc.queryForObject("SELECT COUNT(*) FROM token_calls WHERE deleted_at IS NULL", Long.class);
        var calls = jdbc.query("""
            SELECT * FROM token_calls WHERE deleted_at IS NULL ORDER BY created_at DESC, id LIMIT ? OFFSET ?
            """, CallService::call, size, (long) page * size);
        return new CallPage(calls, page, size, total, total / size + (total % size == 0 ? 0 : 1));
    }

    public void delete(UUID author, UUID id) {
        int deleted = jdbc.update("""
            UPDATE token_calls SET deleted_at = CURRENT_TIMESTAMP WHERE id = ? AND author_id = ? AND deleted_at IS NULL
            """, id, author);
        if (deleted == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Кол не найден");
        }
    }

    private static Call call(ResultSet row, int index) throws SQLException {
        return new Call(row.getObject("id", UUID.class), row.getObject("author_id", UUID.class), row.getString("mint"),
            row.getString("call_text"), row.getString("token_symbol"), row.getBigDecimal("price_usd"),
            row.getObject("created_at", OffsetDateTime.class).toInstant());
    }

    record Call(UUID id, UUID authorId, String mint, String text, String tokenSymbol, BigDecimal priceUsdAtPublication,
                Instant createdAt) {}
    record CallPage(List<Call> content, int page, int size, long totalElements, long totalPages) {}
}
