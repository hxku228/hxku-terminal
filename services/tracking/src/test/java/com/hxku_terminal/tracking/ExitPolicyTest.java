package com.hxku_terminal.tracking;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ExitPolicyTest {
    @Test
    void triggersAtStopLossAndTakeProfitBoundaries() {
        var entry = new BigDecimal("0.15");
        assertEquals("STOP_LOSS", ExitPolicy.reason(entry, new BigDecimal("0.135"), 10, 25));
        assertEquals("TAKE_PROFIT", ExitPolicy.reason(entry, new BigDecimal("0.1875"), 10, 25));
        assertNull(ExitPolicy.reason(entry, new BigDecimal("0.1874"), 10, 25));
    }
}
