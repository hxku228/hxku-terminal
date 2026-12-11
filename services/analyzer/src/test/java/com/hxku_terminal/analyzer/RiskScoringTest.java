package com.hxku_terminal.analyzer;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class RiskScoringTest {
    @Test
    void scoresLowLiquidityAndCapsCombinedRisk() {
        var lowRisk = new RiskScoring.Signals(BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, false);
        assertEquals(0, RiskScoring.score(lowRisk, new BigDecimal("10000")));
        assertEquals(20, RiskScoring.score(lowRisk, new BigDecimal("9999")));
        assertEquals(0, RiskScoring.score(lowRisk, null));
        var highRisk = new RiskScoring.Signals(new BigDecimal("10"), new BigDecimal("50"),
            new BigDecimal("25"), true);
        assertEquals(100, RiskScoring.score(highRisk, new BigDecimal("9999")));
    }
}
