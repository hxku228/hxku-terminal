package com.hxku_terminal.analyzer;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class RiskScoringTest {
    @Test
    void scoresLowLiquidityAndCapsCombinedRisk() {
        var lowRisk = new RiskScoring.Signals(BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, false);
        assertEquals(0, RiskScoring.evaluate(lowRisk, new BigDecimal("10000")).score());
        assertEquals(new RiskScoring.Evaluation(20, List.of("LOW_LIQUIDITY")),
            RiskScoring.evaluate(lowRisk, new BigDecimal("9999")));
        assertEquals(0, RiskScoring.evaluate(lowRisk, null).score());
        var highRisk = new RiskScoring.Signals(new BigDecimal("10"), new BigDecimal("50"),
            new BigDecimal("25"), true);
        var assessment = RiskScoring.evaluate(highRisk, new BigDecimal("9999"));
        assertEquals(100, assessment.score());
        assertEquals(5, assessment.flags().size());
    }
}
