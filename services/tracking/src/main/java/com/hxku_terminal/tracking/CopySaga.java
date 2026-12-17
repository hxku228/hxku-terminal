package com.hxku_terminal.tracking;

import static com.hxku_terminal.tracking.SagaEvents.id;
import static com.hxku_terminal.tracking.SagaEvents.text;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Profile("demo")
class CopySaga {
    private static final BigDecimal BUY_AMOUNT = new BigDecimal("0.1");
    private static final BigDecimal BUDGET = new BigDecimal("0.1");
    private static final int STOP_LOSS_PERCENT = 10;
    private static final int TAKE_PROFIT_PERCENT = 25;
    private final JdbcTemplate jdbc;
    private final SagaEvents events;

    CopySaga(JdbcTemplate jdbc, SagaEvents events) {
        this.jdbc = jdbc;
        this.events = events;
    }

    @Transactional
    public TriggerResult sourceSwap(UUID user, UUID wallet, String mint, String signature, int instructionIndex) {
        var addresses = jdbc.query("""
            SELECT wallet_address, notifications_enabled FROM tracked_wallets
            WHERE id = ? AND user_id = ? AND active = TRUE FOR UPDATE
            """, (row, index) -> new TrackedAddress(row.getString(1), row.getBoolean(2)), wallet, user);
        if (addresses.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Отслеживаемый кошелёк не найден");
        }

        var linked = jdbc.query("SELECT trading_wallet_id FROM copy_budgets WHERE tracked_wallet_id = ? FOR UPDATE",
            (row, index) -> row.getObject(1, UUID.class), wallet);
        if (linked.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Для автопокупки сначала привяжите торговый кошелёк");
        }
        UUID tradingWallet = linked.get(0);

        var previous = jdbc.query("""
            SELECT id, intent_id, mint FROM source_swaps
            WHERE tracked_wallet_id = ? AND signature = ? AND instruction_index = ?
            """, (row, index) -> new SavedSwap(row.getObject(1, UUID.class), row.getObject(2, UUID.class),
            row.getString(3)), wallet, signature, instructionIndex);
        if (!previous.isEmpty()) {
            var saved = previous.get(0);
            if (!saved.mint().equals(mint)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Эта операция уже сохранена с другим mint");
            }
            return new TriggerResult(saved.id(), saved.intentId(), tradingWallet);
        }

        UUID activity = UUID.randomUUID();
        UUID correlation = UUID.randomUUID();
        UUID intent = reserve(user, wallet, mint);
        jdbc.update("""
            INSERT INTO source_swaps (id, tracked_wallet_id, signature, instruction_index, mint, intent_id)
            VALUES (?, ?, ?, ?, ?, ?)
            """, activity, wallet, signature, instructionIndex, mint, intent);
        var tracked = addresses.get(0);
        if (tracked.notificationsEnabled()) {
            var details = events.body().put("id", activity.toString()).put("trackedWalletId", wallet.toString())
                .put("walletAddress", tracked.address()).put("signature", signature).put("instructionIndex", instructionIndex)
                .put("type", "BUY").put("mint", mint).put("tokenAmountRaw", "100000000").put("tokenDecimals", 6)
                .put("occurredAt", Instant.now().toString());
            var notice = events.body().put("userId", user.toString());
            notice.set("activity", details);
            events.enqueue("tracking.wallet.activity.detected", user.toString(), correlation, notice);
        }
        if (intent != null) {
            var body = command(intent, wallet, user, tradingWallet, mint, "BUY", "COPY_BUY")
                .put("sourceSignature", signature).put("sourceInstructionIndex", instructionIndex)
                .put("buyAmountSol", BUY_AMOUNT).putNull("sellQuantityRaw").putNull("positionId");
            events.enqueue("tracking.copy.order.requested", tradingWallet + ":" + mint, correlation, body);
        }
        return new TriggerResult(activity, intent, tradingWallet);
    }

    @Transactional
    public void bindTradingWallet(UUID user, UUID trackedWallet, UUID tradingWallet) {
        var owned = jdbc.query("""
            SELECT id FROM tracked_wallets WHERE id = ? AND user_id = ? AND active = TRUE FOR UPDATE
            """, (row, index) -> row.getObject(1, UUID.class), trackedWallet, user);
        if (owned.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Отслеживаемый кошелёк не найден");
        }
        jdbc.update("""
            INSERT INTO copy_budgets (tracked_wallet_id, trading_wallet_id, budget_sol)
            VALUES (?, ?, ?) ON CONFLICT DO NOTHING
            """, trackedWallet, tradingWallet, BUDGET);
        boolean linked = Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS (SELECT 1 FROM copy_budgets WHERE tracked_wallet_id = ? AND trading_wallet_id = ?)
            """, Boolean.class, trackedWallet, tradingWallet));
        if (!linked) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Демо-привязка конфликтует с существующей");
        }
    }

    private UUID reserve(UUID user, UUID wallet, String mint) {
        // Demo policy: one successful purchase per mint and one outstanding purchase per budget.
        int reserved = jdbc.update("""
            UPDATE copy_budgets SET reserved_sol = reserved_sol + ?
            WHERE tracked_wallet_id = ? AND reserved_sol = 0 AND budget_sol - spent_sol >= ?
              AND NOT EXISTS (SELECT 1 FROM copy_intents WHERE tracked_wallet_id = ? AND mint = ?
                              AND side = 'BUY' AND status IN ('PENDING', 'EXECUTED'))
            """, BUY_AMOUNT, wallet, BUY_AMOUNT, wallet, mint);
        if (reserved == 0) {
            return null;
        }

        UUID intent = UUID.randomUUID();
        jdbc.update("""
            INSERT INTO copy_intents (id, tracked_wallet_id, user_id, mint, side, amount_sol, stop_loss_percent, take_profit_percent)
            VALUES (?, ?, ?, ?, 'BUY', ?, ?, ?)
            """, intent, wallet, user, mint, BUY_AMOUNT, STOP_LOSS_PERCENT, TAKE_PROFIT_PERCENT);
        return intent;
    }

    @Transactional
    @KafkaListener(topics = {"trade.executed", "trade.failed", "trade.rejected", "portfolio.position.opened",
        "portfolio.position.closed", "md.price.tick"})
    public void receive(ConsumerRecord<String, String> record) {
        var event = events.parse(record);
        switch (event.type()) {
            case "trade.executed", "trade.failed", "trade.rejected" -> complete(event.type(), event.payload());
            case "portfolio.position.opened" -> open(event.payload());
            case "portfolio.position.closed" -> close(event.payload());
            case "md.price.tick" -> price(event);
            default -> throw new IllegalArgumentException("Unsupported event: " + event.type());
        }
    }

    private void complete(String type, JsonNode payload) {
        UUID intent = id(payload, "intentId");
        String state = switch (type) {
            case "trade.executed" -> "EXECUTED";
            case "trade.failed" -> "FAILED";
            default -> "REJECTED";
        };
        var intents = jdbc.query("""
            SELECT tracked_wallet_id, user_id, amount_sol, position_id, side, mint
            FROM copy_intents WHERE id = ? AND status = 'PENDING' FOR UPDATE
            """, (row, index) -> new Pending(row.getObject(1, UUID.class), row.getObject(2, UUID.class),
            row.getBigDecimal(3), row.getObject(4, UUID.class), row.getString(5), row.getString(6)), intent);
        if (intents.isEmpty()) {
            return;
        }
        var pending = intents.get(0);
        if (!pending.userId().equals(id(payload, "userId")) || !pending.side().equals(text(payload, "side"))
                || !pending.mint().equals(text(payload, "mint"))) {
            throw new IllegalArgumentException("Order result does not match copy intent");
        }
        jdbc.update("UPDATE copy_intents SET status = ? WHERE id = ?", state, intent);
        if (pending.side().equals("BUY")) {
            BigDecimal spent = state.equals("EXECUTED") ? pending.amount() : BigDecimal.ZERO;
            jdbc.update("""
                UPDATE copy_budgets SET reserved_sol = reserved_sol - ?, spent_sol = spent_sol + ?
                WHERE tracked_wallet_id = ?
                """, pending.amount(), spent, pending.wallet());
        } else if (!state.equals("EXECUTED")) {
            jdbc.update("""
                UPDATE copied_positions SET state = 'OPEN', exit_retry_after = ?
                WHERE id = ? AND state = 'EXIT_PENDING'
                """, sqlTime(Instant.now().plusSeconds(5)), pending.position());
        }
    }

    private void open(JsonNode payload) {
        UUID openingIntent = id(payload, "openingIntentId");
        UUID wallet = id(payload, "copySettingsId");
        UUID user = id(payload, "userId");
        String mint = text(payload, "mint");
        jdbc.update("""
            INSERT INTO copied_positions (id, opening_intent_id, tracked_wallet_id, user_id, mint,
                quantity_raw, entry_price, opened_at, version, state, stop_loss_percent, take_profit_percent)
            SELECT ?, id, tracked_wallet_id, user_id, mint, ?, ?, ?, ?, 'OPEN', stop_loss_percent, take_profit_percent
            FROM copy_intents WHERE id = ? AND tracked_wallet_id = ? AND user_id = ? AND mint = ? AND side = 'BUY'
            ON CONFLICT DO NOTHING
            """, id(payload, "positionId"), text(payload, "quantityRaw"),
            payload.path("entryPriceUsd").isNumber() ? payload.path("entryPriceUsd").decimalValue() : null,
            sqlTime(Instant.parse(text(payload, "openedAt"))), payload.path("version").asInt(), openingIntent, wallet, user, mint);
    }

    private void close(JsonNode payload) {
        jdbc.update("""
            UPDATE copied_positions SET state = 'CLOSED', quantity_raw = '0', version = ?
            WHERE id = ? AND opening_intent_id = ? AND user_id = ? AND version < ?
            """, payload.path("version").asInt(), id(payload, "positionId"), id(payload, "openingIntentId"),
            id(payload, "userId"), payload.path("version").asInt());
    }

    private void price(SagaEvents.Envelope event) {
        String mint = text(event.payload(), "mint");
        Instant observed = Instant.parse(text(event.payload(), "observedAt")).truncatedTo(ChronoUnit.MICROS);
        Instant now = Instant.now();
        BigDecimal price = event.payload().path("priceUsd").decimalValue();
        if (observed.isBefore(now.minusSeconds(10)) || observed.isAfter(now) || price.signum() <= 0) {
            return;
        }
        var positions = jdbc.query("""
            SELECT p.id, p.tracked_wallet_id, p.user_id, p.quantity_raw, p.entry_price, b.trading_wallet_id,
                   p.stop_loss_percent, p.take_profit_percent
            FROM copied_positions p JOIN copy_budgets b ON b.tracked_wallet_id = p.tracked_wallet_id
            WHERE p.mint = ? AND p.state = 'OPEN' AND p.entry_price > 0 AND p.opened_at <= ?
              AND (p.last_tick_at IS NULL OR p.last_tick_at < ?)
              AND (p.exit_retry_after IS NULL OR p.exit_retry_after <= ?)
            ORDER BY p.id FOR UPDATE OF p
            """, (row, index) -> new OpenPosition(row.getObject(1, UUID.class), row.getObject(2, UUID.class),
            row.getObject(3, UUID.class), row.getString(4), row.getBigDecimal(5), row.getObject(6, UUID.class),
            row.getInt(7), row.getInt(8)),
            mint, sqlTime(observed), sqlTime(observed), sqlTime(observed));

        for (var position : positions) {
            jdbc.update("UPDATE copied_positions SET last_tick_at = ? WHERE id = ?", sqlTime(observed), position.id());
            String reason = ExitPolicy.reason(position.entryPrice(), price, position.stopLossPercent(), position.takeProfitPercent());
            if (reason != null) {
                requestExit(position, mint, reason, event.correlationId());
            }
        }
    }

    private void requestExit(OpenPosition position, String mint, String reason, UUID correlation) {
        UUID intent = UUID.randomUUID();
        jdbc.update("UPDATE copied_positions SET state = 'EXIT_PENDING' WHERE id = ?", position.id());
        jdbc.update("""
            INSERT INTO copy_intents (id, tracked_wallet_id, user_id, mint, side, amount_sol, position_id,
                stop_loss_percent, take_profit_percent)
            VALUES (?, ?, ?, ?, 'SELL', 0, ?, ?, ?)
            """, intent, position.wallet(), position.user(), mint, position.id(),
            position.stopLossPercent(), position.takeProfitPercent());
        var body = command(intent, position.wallet(), position.user(), position.tradingWallet(), mint, "SELL", reason)
            .put("positionId", position.id().toString()).put("sellQuantityRaw", position.quantity())
            .putNull("buyAmountSol").putNull("sourceSignature").putNull("sourceInstructionIndex");
        ((ObjectNode) body.get("exitSettings")).put("stopLossPercent", position.stopLossPercent())
            .put("takeProfitPercent", position.takeProfitPercent());
        events.enqueue("tracking.copy.order.requested", position.tradingWallet() + ":" + mint, correlation, body);
    }

    private ObjectNode command(UUID intent, UUID wallet, UUID user, UUID tradingWallet, String mint, String side, String reason) {
        var body = events.body().put("intentId", intent.toString()).put("copySettingsId", wallet.toString())
            .put("userId", user.toString()).put("tradingWalletId", tradingWallet.toString())
            .put("mint", mint).put("side", side).put("reason", reason)
            .put("maxSlippage", 2).put("maxPriorityFeeLamports", 100000).put("maxTipLamports", 100000);
        body.putObject("exitSettings").put("stopLossPercent", STOP_LOSS_PERCENT).put("takeProfitPercent", TAKE_PROFIT_PERCENT)
            .put("maxSlippage", 2).put("maxPriorityFeeLamports", 100000).put("maxTipLamports", 100000);
        return body;
    }

    public SagaStatus status(UUID user, UUID intent) {
        return jdbc.query("""
            SELECT i.id, i.status, b.trading_wallet_id, b.budget_sol, b.reserved_sol, b.spent_sol, p.id AS position_id, p.state
            FROM copy_intents i JOIN copy_budgets b ON b.tracked_wallet_id = i.tracked_wallet_id
            LEFT JOIN copied_positions p ON p.opening_intent_id = i.id OR p.id = i.position_id
            WHERE i.id = ? AND i.user_id = ?
            """, (row, index) -> new SagaStatus(row.getObject("id", UUID.class), row.getString("status"),
            row.getObject("trading_wallet_id", UUID.class), row.getBigDecimal("budget_sol"),
            row.getBigDecimal("reserved_sol"), row.getBigDecimal("spent_sol"),
            row.getObject("position_id", UUID.class), row.getString("state")), intent, user)
            .stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Намерение не найдено"));
    }

    @Transactional
    public void demoPrice(UUID user, String mint, BigDecimal priceUsd, Instant observedAt) {
        boolean ownsPosition = Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS (SELECT 1 FROM copied_positions WHERE user_id = ? AND mint = ?)
            """, Boolean.class, user, mint));
        if (!ownsPosition) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Демо-позиция для этого токена не найдена");
        }
        var payload = events.body().put("mint", mint).put("priceUsd", priceUsd)
            .put("observedAt", observedAt.toString());
        events.enqueue("md.price.tick", mint, UUID.randomUUID(), payload);
    }

    private static OffsetDateTime sqlTime(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    record TriggerResult(UUID activityId, UUID intentId, UUID tradingWalletId) {}
    record SagaStatus(UUID intentId, String status, UUID tradingWalletId, BigDecimal budgetSol, BigDecimal reservedSol,
                      BigDecimal spentSol, UUID positionId, String positionState) {}
    private record TrackedAddress(String address, boolean notificationsEnabled) {}
    private record SavedSwap(UUID id, UUID intentId, String mint) {}
    private record Pending(UUID wallet, UUID userId, BigDecimal amount, UUID position, String side, String mint) {}
    private record OpenPosition(UUID id, UUID wallet, UUID user, String quantity, BigDecimal entryPrice, UUID tradingWallet,
                                int stopLossPercent, int takeProfitPercent) {}
}
