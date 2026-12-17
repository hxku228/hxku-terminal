package com.hxku_terminal.analyzer;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

record AnalysisSnapshot(TokenAnalysis analysis, List<PoolAnalysis> poolAnalysis) {
    record TokenAnalysis(Instant analyzedAt, Integer riskScore, BigDecimal devHoldingPercent,
                         BigDecimal top10HoldersPercent, BigDecimal bundleHoldingPercent,
                         Boolean freezeAuthorityEnabled) {}

    record PoolAnalysis(String address, BigDecimal liquidity, BigDecimal lpLockedPercent, String dex) {}
}
