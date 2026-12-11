package com.hxku_terminal.trading;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MockSwapExecutorTest {
    @Test
    void delayedFailureKeepsTheSameMockSignatureAcrossStatusChecks() {
        var executor = new MockSwapExecutor();
        var order = UUID.randomUUID();
        var command = new ObjectMapper().createObjectNode().put("side", "BUY")
            .put("mint", "8P5BGPTwLDJC55Tua37C7yQiVM6WVXJw3LDetTjeAaxa");
        assertEquals(Duration.ofSeconds(12), executor.confirmationDelay(command));
        assertTrue(executor.confirmedFailure(command));
        assertEquals(executor.signature(order), new MockSwapExecutor().signature(order));
        assertTrue(executor.signature(order).matches("[1-9A-HJ-NP-Za-km-z]{64,88}"));
    }
}
