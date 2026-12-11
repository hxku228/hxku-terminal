package com.hxku_terminal.analyzer;

import java.math.BigDecimal;

final class RiskScoring {
    private static final BigDecimal LOW_LIQUIDITY_USD = new BigDecimal("10000");

    private RiskScoring() {}

    static int score(Signals signals, BigDecimal liquidity) {
        int score = 0;
        if (signals.devHoldingPercent().compareTo(BigDecimal.TEN) >= 0) {
            score += 25;
        }
        if (signals.top10HoldersPercent().compareTo(BigDecimal.valueOf(50)) >= 0) {
            score += 25;
        }
        if (signals.bundleHoldingPercent().compareTo(BigDecimal.valueOf(25)) >= 0) {
            score += 20;
        }
        if (signals.freezeAuthorityEnabled()) {
            score += 30;
        }
        if (liquidity != null && liquidity.compareTo(LOW_LIQUIDITY_USD) < 0) {
            score += 20;
        }
        return Math.min(100, score);
    }

    record Signals(BigDecimal devHoldingPercent, BigDecimal top10HoldersPercent,
                   BigDecimal bundleHoldingPercent, boolean freezeAuthorityEnabled) {}
}
