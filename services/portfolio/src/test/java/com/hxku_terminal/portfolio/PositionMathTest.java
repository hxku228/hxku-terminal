package com.hxku_terminal.portfolio;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PositionMathTest {
    @Test
    void includesFeesFromBothExecutionsAndLeavesUnknownPricesUnknown() {
        var entry = new BigDecimal("15");
        var fee = new BigDecimal("0.01575");
        var outcome = PositionMath.pnl(entry, new BigDecimal("20"), BigDecimal.ZERO, fee, fee);
        assertEquals(new BigDecimal("4.96850"), outcome.usd());
        assertNotNull(outcome.percent());
        assertNull(PositionMath.pnl(entry, BigDecimal.ZERO, null, fee, BigDecimal.ZERO).usd());
    }
}
