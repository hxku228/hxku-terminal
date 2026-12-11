package com.hxku_terminal.trading;

import static com.hxku_terminal.trading.SagaEvents.text;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("demo")
class MockSwapExecutor {
    private static final String FAILED_MINT = "Fjyq3ffGsQjb3YEvdPjQAZiCGCh1hYftWvhReL9f9BzT";
    private static final String DELAYED_MINT = "8P5BGPTwLDJC55Tua37C7yQiVM6WVXJw3LDetTjeAaxa";
    static final long NETWORK_FEE = 105000;
    static final int DECIMALS = 6;
    static final BigDecimal SOL_PRICE = new BigDecimal("150");
    static final BigDecimal BUY_PRICE = new BigDecimal("0.15");

    String rejection(JsonNode command, BigDecimal balance) {
        if (command.path("maxPriorityFeeLamports").asLong(-1) < 100000) {
            return "PRIORITY_FEE_LIMIT_EXCEEDED";
        }
        BigDecimal principal = "BUY".equals(text(command, "side"))
            ? command.path("buyAmountSol").decimalValue() : BigDecimal.ZERO;
        if (principal.add(BigDecimal.valueOf(NETWORK_FEE, 9)).compareTo(balance) > 0) {
            return "INSUFFICIENT_BALANCE";
        }
        return null;
    }

    Duration confirmationDelay(JsonNode command) {
        if ("BUY".equals(text(command, "side")) && DELAYED_MINT.equals(text(command, "mint"))) {
            return Duration.ofSeconds(12);
        }
        return Duration.ZERO;
    }

    boolean confirmedFailure(JsonNode command) {
        String mint = text(command, "mint");
        return "BUY".equals(text(command, "side")) && (FAILED_MINT.equals(mint) || DELAYED_MINT.equals(mint));
    }

    String signature(UUID orderId) {
        // Deterministic base58 string for the mock, generated without Solana keys.
        return mockIdentifier("SHA-512", orderId);
    }

    String address(UUID walletId) {
        return mockIdentifier("SHA-256", walletId);
    }

    private static String mockIdentifier(String algorithm, UUID id) {
        try {
            byte[] bytes = MessageDigest.getInstance(algorithm).digest(id.toString().getBytes(StandardCharsets.UTF_8));
            return base58(bytes);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static String base58(byte[] bytes) {
        String alphabet = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz";
        var radix = BigInteger.valueOf(58);
        var value = new BigInteger(1, bytes);
        var encoded = new StringBuilder();
        while (value.signum() > 0) {
            var parts = value.divideAndRemainder(radix);
            encoded.append(alphabet.charAt(parts[1].intValue()));
            value = parts[0];
        }
        for (byte b : bytes) {
            if (b != 0) break;
            encoded.append('1');
        }
        return encoded.reverse().toString();
    }
}
