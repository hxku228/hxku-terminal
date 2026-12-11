package com.hxku_terminal.tracking;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class TrackedWalletService {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    TrackedWalletService(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    @Transactional
    public TrackedWallet create(UUID userId, UUID key, JsonNode request) {
        int claimed = jdbc.update("""
            INSERT INTO tracked_wallet_create_requests (user_id, idempotency_key, request_body)
            VALUES (?, ?, ?) ON CONFLICT DO NOTHING
            """, userId, key, encode(request));
        if (claimed == 0) {
            return replay(userId, key, request);
        }

        var addressNode = request.path("walletAddress");
        if (!addressNode.isTextual() || !SolanaAddress.isValid(addressNode.textValue())) {
            throw badRequest("Некорректный адрес кошелька");
        }
        var wallet = new TrackedWallet(UUID.randomUUID(), addressNode.textValue(), label(request.path("label")),
            notificationsEnabled(request.path("notificationsEnabled")), Instant.now().truncatedTo(ChronoUnit.MICROS));

        int inserted = jdbc.update("""
            INSERT INTO tracked_wallets (id, user_id, wallet_address, label, notifications_enabled, created_at)
            VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING
            """, wallet.id(), userId, wallet.walletAddress(), wallet.label(), wallet.notificationsEnabled(),
            wallet.createdAt().atOffset(ZoneOffset.UTC));
        if (inserted == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Кошелёк уже отслеживается");
        }
        jdbc.update("""
            UPDATE tracked_wallet_create_requests SET response_body = ?
            WHERE user_id = ? AND idempotency_key = ?
            """, encode(wallet), userId, key);
        return wallet;
    }

    private TrackedWallet replay(UUID userId, UUID key, JsonNode request) {
        return jdbc.queryForObject("""
            SELECT request_body, response_body FROM tracked_wallet_create_requests
            WHERE user_id = ? AND idempotency_key = ?
            """, (row, index) -> {
                if (!request.equals(decode(row.getString("request_body"), JsonNode.class))) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "Idempotency-Key уже использован с другим телом");
                }
                return decode(row.getString("response_body"), TrackedWallet.class);
            }, userId, key);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public TrackedWallet.Page list(UUID userId, int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw badRequest("Некорректные параметры пагинации");
        }
        long total = jdbc.queryForObject("""
            SELECT COUNT(*) FROM tracked_wallets WHERE user_id = ? AND active = TRUE
            """, Long.class, userId);
        var content = jdbc.query("""
            SELECT id, wallet_address, label, notifications_enabled, created_at
            FROM tracked_wallets WHERE user_id = ? AND active = TRUE
            ORDER BY created_at DESC, id LIMIT ? OFFSET ?
            """, TrackedWalletService::mapWallet, userId, size, (long) page * size);
        long totalPages = total / size + (total % size == 0 ? 0 : 1);
        return new TrackedWallet.Page(content, page, size, total, totalPages);
    }

    public TrackedWallet get(UUID userId, UUID id) {
        return jdbc.query("""
            SELECT id, wallet_address, label, notifications_enabled, created_at
            FROM tracked_wallets WHERE user_id = ? AND id = ? AND active = TRUE
            """, TrackedWalletService::mapWallet, userId, id).stream().findFirst().orElseThrow(TrackedWalletService::notFound);
    }

    @Transactional
    public TrackedWallet update(UUID userId, UUID id, JsonNode request) {
        int knownFields = (request.has("label") ? 1 : 0) + (request.has("notificationsEnabled") ? 1 : 0);
        if (!request.isObject() || knownFields == 0 || request.size() != knownFields) {
            throw badRequest("Передайте label или notificationsEnabled");
        }
        String label = request.has("label") ? label(request.path("label")) : null;
        Boolean notifications = request.has("notificationsEnabled") ? notificationsEnabled(request.path("notificationsEnabled")) : null;
        int updated = jdbc.update("""
            UPDATE tracked_wallets SET label = COALESCE(?, label), notifications_enabled = COALESCE(?, notifications_enabled)
            WHERE user_id = ? AND id = ? AND active = TRUE
            """, label, notifications, userId, id);
        if (updated == 0) {
            throw notFound();
        }
        return get(userId, id);
    }

    public void remove(UUID userId, UUID id) {
        int updated = jdbc.update("""
            UPDATE tracked_wallets SET active = NULL WHERE user_id = ? AND id = ? AND active = TRUE
            """, userId, id);
        if (updated == 0) {
            throw notFound();
        }
    }

    private static TrackedWallet mapWallet(ResultSet row, int index) throws SQLException {
        return new TrackedWallet(row.getObject("id", UUID.class), row.getString("wallet_address"),
            row.getString("label"), row.getBoolean("notifications_enabled"),
            row.getObject("created_at", OffsetDateTime.class).toInstant());
    }

    private static String label(JsonNode node) {
        if (!node.isTextual()) {
            throw badRequest("label должен быть строкой длиной от 1 до 100 символов");
        }
        String label = node.textValue();
        int length = label.codePointCount(0, label.length());
        if (length < 1 || length > 100 || label.indexOf(0) >= 0) {
            throw badRequest("Некорректное значение label");
        }
        return label;
    }

    private static boolean notificationsEnabled(JsonNode node) {
        if (!node.isBoolean()) {
            throw badRequest("notificationsEnabled должен быть true или false");
        }
        return node.booleanValue();
    }

    private String encode(Object data) {
        try {
            return mapper.writeValueAsString(data);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Cannot serialize tracked wallet operation", exception);
        }
    }

    private <T> T decode(String data, Class<T> type) {
        try {
            return mapper.readValue(data, type);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Cannot read tracked wallet operation", exception);
        }
    }

    private static ResponseStatusException badRequest(String detail) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, detail);
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Отслеживаемый кошелёк не найден");
    }
}
