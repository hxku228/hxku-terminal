package com.hxku_terminal.trading;

import static com.hxku_terminal.trading.SagaEvents.id;
import static com.hxku_terminal.trading.SagaEvents.text;
import static com.hxku_terminal.trading.MockSwapExecutor.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
@Profile("demo")
class CopyOrders {
    private final JdbcTemplate jdbc;
    private final SagaEvents events;
    private final MockSwapExecutor executor;
    private final DemoWallets wallets;
    private final TransactionTemplate transaction;

    CopyOrders(JdbcTemplate jdbc, SagaEvents events, MockSwapExecutor executor, DemoWallets wallets,
               TransactionTemplate transaction) {
        this.jdbc = jdbc;
        this.events = events;
        this.executor = executor;
        this.wallets = wallets;
        this.transaction = transaction;
    }

    @Transactional
    @KafkaListener(topics = "tracking.copy.order.requested")
    public void receive(ConsumerRecord<String, String> record) {
        var event = events.parse(record);
        var command = event.payload();
        validate(command, record.key());
        UUID intent = id(command, "intentId");
        UUID order = UUID.randomUUID();
        var wallet = wallets.find(id(command, "tradingWalletId"), id(command, "userId"));
        String rejection = wallet.isEmpty() || !wallet.get().canTrade()
            ? "WALLET_NOT_READY" : executor.rejection(command, wallet.get().balanceSol());
        String signature = rejection == null ? executor.signature(order) : null;
        var confirmAfter = Instant.now().plus(executor.confirmationDelay(command)).atOffset(ZoneOffset.UTC);
        int inserted = jdbc.update("""
            INSERT INTO copy_orders (id, intent_id, user_id, correlation_id, request, status, signature, confirm_after)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING
            """, order, intent, id(command, "userId"), event.correlationId(), command.toString(),
            rejection == null ? "PENDING" : "REJECTED", signature, confirmAfter);
        if (inserted == 1 && rejection != null) {
            var result = result(order, command).put("reason", rejection);
            storeResult(order, event.correlationId(), "REJECTED", "trade.rejected", result);
        }
    }

    @Scheduled(fixedDelay = 1000)
    void checkPending() {
        transaction.executeWithoutResult(status -> {
            var orders = jdbc.query("""
                SELECT id, correlation_id, request, signature, confirm_after FROM copy_orders
                WHERE status = 'PENDING' ORDER BY confirm_after, id LIMIT 10 FOR UPDATE SKIP LOCKED
                """, (row, index) -> new PendingOrder(row.getObject(1, UUID.class), row.getObject(2, UUID.class),
                events.read(row.getString(3)), row.getString(4), row.getObject(5, OffsetDateTime.class).toInstant()));
            for (var order : orders) {
                jdbc.update("UPDATE copy_orders SET status_checks = status_checks + 1 WHERE id = ?", order.id());
                if (!Instant.now().isBefore(order.confirmAfter())) {
                    resolve(order);
                }
            }
        });
    }

    private void resolve(PendingOrder order) {
        var command = order.request();
        var result = result(order.id(), command).put("signature", order.signature())
            .put("networkFeeLamports", NETWORK_FEE).put("tipLamports", 0)
            .put("solPriceUsd", SOL_PRICE).put("executedAt", Instant.now().toString());
        if (executor.confirmedFailure(command)) {
            storeResult(order.id(), order.correlation(), "FAILED", "trade.failed",
                result.put("reason", "TRANSACTION_CONFIRMED_FAILED"));
            return;
        }

        boolean buy = "BUY".equals(text(command, "side"));
        BigDecimal price = buy ? BUY_PRICE : new BigDecimal(
            "STOP_LOSS".equals(text(command, "reason")) ? "0.13" : "0.20");
        BigDecimal quantityRaw;
        BigDecimal amountSol;
        if (buy) {
            amountSol = command.path("buyAmountSol").decimalValue();
            quantityRaw = amountSol.multiply(SOL_PRICE).movePointRight(DECIMALS)
                .divideToIntegralValue(price).setScale(0);
        } else {
            quantityRaw = new BigDecimal(text(command, "sellQuantityRaw"));
            amountSol = quantityRaw.movePointLeft(DECIMALS).multiply(price).divide(SOL_PRICE, 9, RoundingMode.DOWN);
        }
        result.put("quantityRaw", quantityRaw.toPlainString()).put("tokenDecimals", DECIMALS)
            .put("amountSol", amountSol).put("executionPriceUsd", price).put("amountUsd", amountSol.multiply(SOL_PRICE));
        storeResult(order.id(), order.correlation(), "EXECUTED", "trade.executed", result);
    }

    private ObjectNode result(UUID order, JsonNode command) {
        var result = events.body().put("orderId", order.toString());
        for (String name : new String[]{"intentId", "userId", "copySettingsId", "tradingWalletId", "mint", "side", "positionId"}) {
            result.set(name, command.path(name));
        }
        return result;
    }

    private void storeResult(UUID order, UUID correlation, String status, String topic, ObjectNode body) {
        jdbc.update("UPDATE copy_orders SET status = ?, result = ? WHERE id = ?", status, body.toString(), order);
        events.enqueue(topic, text(body, "tradingWalletId") + ":" + text(body, "mint"), correlation, body);
    }

    public OrderStatus status(UUID user, UUID intent) {
        return jdbc.query("""
            SELECT id, intent_id, status, signature, status_checks, result FROM copy_orders
            WHERE user_id = ? AND intent_id = ?
            """, (row, index) -> new OrderStatus(row.getObject(1, UUID.class), row.getObject(2, UUID.class),
            row.getString(3), row.getString(4), row.getInt(5),
            row.getString(6) == null ? null : events.read(row.getString(6))), user, intent)
            .stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Ордер не найден"));
    }

    private static void validate(JsonNode command, String key) {
        UUID wallet = id(command, "tradingWalletId");
        id(command, "copySettingsId");
        id(command, "userId");
        String mint = text(command, "mint");
        if (!((wallet + ":" + mint).equals(key)) || !command.path("maxPriorityFeeLamports").isIntegralNumber()) {
            throw new IllegalArgumentException("Invalid copy command");
        }
        switch (text(command, "side")) {
            case "BUY" -> {
                if (!command.path("buyAmountSol").isNumber() ||
                        command.path("buyAmountSol").decimalValue().compareTo(new BigDecimal("0.000000001")) < 0
                        || !command.path("positionId").isNull()) {
                    throw new IllegalArgumentException("Invalid BUY command");
                }
            }
            case "SELL" -> {
                id(command, "positionId");
                if (!text(command, "sellQuantityRaw").matches("[1-9][0-9]{0,79}")) {
                    throw new IllegalArgumentException("Invalid SELL quantity");
                }
            }
            default -> throw new IllegalArgumentException("Invalid side");
        }
    }

    record OrderStatus(UUID orderId, UUID intentId, String status, String signature, int statusChecks, JsonNode result) {}
    private record PendingOrder(UUID id, UUID correlation, JsonNode request, String signature, Instant confirmAfter) {}
}
