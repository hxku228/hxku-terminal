package com.hxku_terminal.tracking;

import java.math.BigDecimal;

final class ExitPolicy {
    private ExitPolicy() {}

    static String reason(BigDecimal entryPrice, BigDecimal price, int stopLossPercent, int takeProfitPercent) {
        if (price.compareTo(entryPrice.multiply(BigDecimal.valueOf(100L - stopLossPercent, 2))) <= 0) {
            return "STOP_LOSS";
        }
        if (price.compareTo(entryPrice.multiply(BigDecimal.valueOf(100L + takeProfitPercent, 2))) >= 0) {
            return "TAKE_PROFIT";
        }
        return null;
    }
}
