package com.hxku_terminal.analyzer;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

final class RiskScoring {
    private static final BigDecimal LOW_LIQUIDITY_USD = new BigDecimal("10000");

    private RiskScoring() {}

    static Evaluation evaluate(Signals signals, BigDecimal liquidity) {
        int score = 0;
        var flags = new ArrayList<String>();
        if (signals.devHoldingPercent().compareTo(BigDecimal.TEN) >= 0) {
            score += 25;
            flags.add("HIGH_DEV_HOLDING");
        }
        if (signals.top10HoldersPercent().compareTo(BigDecimal.valueOf(50)) >= 0) {
            score += 25;
            flags.add("HIGH_TOP10_HOLDING");
        }
        if (signals.bundleHoldingPercent().compareTo(BigDecimal.valueOf(25)) >= 0) {
            score += 20;
            flags.add("HIGH_BUNDLE_HOLDING");
        }
        if (signals.freezeAuthorityEnabled()) {
            score += 30;
            flags.add("FREEZE_AUTHORITY_ENABLED");
        }
        if (liquidity != null && liquidity.compareTo(LOW_LIQUIDITY_USD) < 0) {
            score += 20;
            flags.add("LOW_LIQUIDITY");
        }
        return new Evaluation(Math.min(100, score), List.copyOf(flags));
    }

    record Evaluation(int score, List<String> flags) {}

    record Signals(BigDecimal devHoldingPercent, BigDecimal top10HoldersPercent,
                   BigDecimal bundleHoldingPercent, boolean freezeAuthorityEnabled) {}
}
