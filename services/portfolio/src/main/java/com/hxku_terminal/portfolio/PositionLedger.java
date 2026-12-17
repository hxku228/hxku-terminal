package com.hxku_terminal.portfolio;

import static com.hxku_terminal.portfolio.SagaEvents.id;
import static com.hxku_terminal.portfolio.SagaEvents.text;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Profile("demo")
class PositionLedger {
    private final JdbcTemplate jdbc;
    private final SagaEvents events;

    PositionLedger(JdbcTemplate jdbc, SagaEvents events) {
        this.jdbc = jdbc;
        this.events = events;
    }

    @KafkaListener(topics = {"trade.executed", "trade.failed", "md.price.tick"})
    @Transactional
    public void receive(ConsumerRecord<String, String> record) {
        var event = events.parse(record);
        var trade = event.payload();
        if ("md.price.tick".equals(event.type())) {
            updateMark(trade);
            return;
        }
        UUID wallet = id(trade, "tradingWalletId");
        UUID user = id(trade, "userId");
        jdbc.update("INSERT INTO portfolio_wallets (trading_wallet_id, user_id) VALUES (?, ?) ON CONFLICT DO NOTHING",
            wallet, user);
        UUID owner = jdbc.queryForObject("SELECT user_id FROM portfolio_wallets WHERE trading_wallet_id = ? FOR UPDATE",
            UUID.class, wallet);
        if (!user.equals(owner)) {
            throw new IllegalArgumentException("Wallet belongs to another user");
        }
        boolean executed = "trade.executed".equals(event.type());
        BigDecimal fees = feesUsd(trade);
        int added = jdbc.update("""
            INSERT INTO trade_results (order_id, intent_id, trading_wallet_id, status, result, fees_usd)
            VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING
            """, id(trade, "orderId"), id(trade, "intentId"), wallet, executed ? "EXECUTED" : "FAILED", trade.toString(), fees);
        if (added == 0 || !executed) {
            return;
        }

        switch (text(trade, "side")) {
            case "BUY" -> open(event, wallet, user, fees);
            case "SELL" -> close(event, wallet, user, fees);
            default -> throw new IllegalArgumentException("Invalid trade side");
        }
    }

    private void open(SagaEvents.Envelope event, UUID wallet, UUID user, BigDecimal fees) {
        var trade = event.payload();
        UUID position = UUID.randomUUID();
        UUID settings = id(trade, "copySettingsId");
        UUID intent = id(trade, "intentId");
        String mint = text(trade, "mint");
        var openedAt = Instant.parse(text(trade, "executedAt"));
        var entryPrice = decimal(trade, "executionPriceUsd");
        var quantity = text(trade, "quantityRaw");
        int decimals = trade.path("tokenDecimals").asInt(-1);
        jdbc.update("""
            INSERT INTO positions (id, trading_wallet_id, mint, copy_settings_id, opening_intent_id,
                bought_quantity_raw, token_decimals, bought_usd, entry_price, buy_fees_usd, opened_at, version)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1)
            """, position, wallet, mint, settings, intent, quantity, decimals, decimal(trade, "amountUsd"),
            entryPrice, fees, sqlTime(openedAt));
        publishPosition("portfolio.position.opened", event.correlationId(), position, user, wallet, mint,
            new OpenPosition(settings, intent, quantity, decimals, entryPrice, openedAt, 1), null);
    }

    private void close(SagaEvents.Envelope event, UUID wallet, UUID user, BigDecimal fees) {
        var trade = event.payload();
        UUID position = id(trade, "positionId");
        String mint = text(trade, "mint");
        var matches = jdbc.query("""
            SELECT copy_settings_id, opening_intent_id, bought_quantity_raw, token_decimals, entry_price, opened_at, version
            FROM positions WHERE id = ? AND trading_wallet_id = ? AND mint = ? AND closed_at IS NULL FOR UPDATE
            """, (row, index) -> new OpenPosition(row.getObject(1, UUID.class), row.getObject(2, UUID.class),
            row.getString(3), row.getInt(4), row.getBigDecimal(5), row.getObject(6, OffsetDateTime.class).toInstant(),
            row.getInt(7) + 1), position, wallet, mint);
        if (matches.isEmpty()) {
            throw new IllegalArgumentException("Position to close was not found");
        }
        var stored = matches.get(0);
        if (!stored.settings().equals(id(trade, "copySettingsId"))
                || !stored.quantity().equals(text(trade, "quantityRaw"))
                || stored.decimals() != trade.path("tokenDecimals").asInt(-1)) {
            throw new IllegalArgumentException("Copy exit must close the entire position");
        }
        var closedAt = Instant.parse(text(trade, "executedAt"));
        jdbc.update("UPDATE positions SET sold_usd = ?, sell_fees_usd = ?, closed_at = ?, version = ? WHERE id = ?",
            decimal(trade, "amountUsd"), fees, sqlTime(closedAt), stored.version(), position);
        publishPosition("portfolio.position.closed", event.correlationId(), position, user, wallet, mint, stored, closedAt);
    }

    private void publishPosition(String topic, UUID correlation, UUID position, UUID user, UUID wallet, String mint,
                                 OpenPosition stored, Instant closedAt) {
        var body = events.body().put("positionId", position.toString()).put("userId", user.toString())
            .put("copySettingsId", stored.settings().toString()).put("tradingWalletId", wallet.toString())
            .put("mint", mint).put("quantityRaw", closedAt == null ? stored.quantity() : "0")
            .put("tokenDecimals", stored.decimals()).put("entryPriceUsd", stored.entryPrice())
            .put("openingIntentId", stored.openingIntent().toString()).put("version", stored.version())
            .put("openedAt", stored.openedAt().toString())
            .put("closedAt", closedAt == null ? null : closedAt.toString());
        events.enqueue(topic, position.toString(), correlation, body);
    }

    private void updateMark(JsonNode payload) {
        String mint = text(payload, "mint");
        var price = decimal(payload, "priceUsd");
        if (price == null || price.signum() <= 0) {
            throw new IllegalArgumentException("Invalid price tick");
        }
        var observed = sqlTime(Instant.parse(text(payload, "observedAt")));
        jdbc.update("""
            INSERT INTO market_marks (mint, price_usd, observed_at) VALUES (?, ?, ?)
            ON CONFLICT DO NOTHING
            """, mint, price, observed);
        jdbc.update("""
            UPDATE market_marks SET price_usd = ?, observed_at = ? WHERE mint = ? AND observed_at < ?
            """, price, observed, mint, observed);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PositionPage list(UUID user, UUID wallet, String status, int page, int size) {
        if (page < 0 || size < 1 || size > 100 || (status != null && !List.of("OPEN", "CLOSED").contains(status))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Некорректные параметры запроса");
        }
        if (!Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS (SELECT 1 FROM portfolio_wallets WHERE trading_wallet_id = ? AND user_id = ?)
            """, Boolean.class, wallet, user))) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Торговый кошелёк не найден");
        }
        String predicate = switch (status == null ? "" : status) {
            case "OPEN" -> " AND p.closed_at IS NULL";
            case "CLOSED" -> " AND p.closed_at IS NOT NULL";
            default -> "";
        };
        String where = " WHERE p.trading_wallet_id = ?" + predicate;
        long total = jdbc.queryForObject("SELECT COUNT(*) FROM positions p" + where, Long.class, wallet);
        var content = jdbc.query("""
            SELECT p.*, m.price_usd, m.observed_at FROM positions p LEFT JOIN market_marks m ON m.mint = p.mint
            """ + where + " ORDER BY p.opened_at DESC, p.id LIMIT ? OFFSET ?", (row, index) -> {
                var opened = row.getObject("opened_at", OffsetDateTime.class).toInstant();
                var closeTime = row.getObject("closed_at", OffsetDateTime.class);
                var closed = closeTime == null ? null : closeTime.toInstant();
                var observed = row.getObject("observed_at", OffsetDateTime.class);
                var quantity = new BigDecimal(row.getString("bought_quantity_raw")).movePointLeft(row.getInt("token_decimals"));
                String count = quantity.stripTrailingZeros().toPlainString();
                var bought = row.getBigDecimal("bought_usd");
                var sold = closed == null ? BigDecimal.ZERO : row.getBigDecimal("sold_usd");
                var mark = row.getBigDecimal("price_usd");
                BigDecimal remaining = closed == null ? (mark == null ? null : mark.multiply(quantity)) : BigDecimal.ZERO;
                var buyFees = row.getBigDecimal("buy_fees_usd");
                var sellFees = closed == null ? BigDecimal.ZERO : row.getBigDecimal("sell_fees_usd");
                var pnl = PositionMath.pnl(bought, sold, remaining, buyFees, sellFees);
                Instant updated = closed != null ? closed :
                    observed != null && observed.toInstant().isAfter(opened) ? observed.toInstant() : opened;
                return new PositionView(row.getObject("id", UUID.class), row.getString("mint"), null, null, bought, sold,
                    count, closed == null ? "0" : count, closed == null ? count : "0", remaining, pnl.usd(), pnl.percent(),
                    closed == null ? "OPEN" : "CLOSED", opened, closed, updated);
            }, wallet, size, (long) page * size);
        return new PositionPage(content, page, size, total, total / size + (total % size == 0 ? 0 : 1));
    }

    private static BigDecimal feesUsd(JsonNode trade) {
        var fees = BigDecimal.valueOf(trade.path("networkFeeLamports").asLong(), 9)
            .add(BigDecimal.valueOf(trade.path("tipLamports").asLong(), 9));
        var sol = decimal(trade, "solPriceUsd");
        if (fees.signum() == 0) {
            return BigDecimal.ZERO;
        }
        return sol == null ? null : fees.multiply(sol);
    }

    private static BigDecimal decimal(JsonNode body, String field) {
        var value = body.path(field);
        return value.isNumber() ? value.decimalValue() : null;
    }

    private static OffsetDateTime sqlTime(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    private record OpenPosition(UUID settings, UUID openingIntent, String quantity, int decimals, BigDecimal entryPrice,
                                Instant openedAt, int version) {}
    record PositionPage(List<PositionView> content, int page, int size, long totalElements, long totalPages) {}
    record PositionView(UUID id, String mint, String symbol, String tokenName, BigDecimal boughtAmountUsd,
                        BigDecimal soldAmountUsd, String boughtQuantity, String soldQuantity, String remainingQuantity,
                        BigDecimal remainingValueUsd, BigDecimal pnlUsd, BigDecimal pnlPercent, String status,
                        Instant openedAt, Instant closedAt, Instant updatedAt) {}
}
