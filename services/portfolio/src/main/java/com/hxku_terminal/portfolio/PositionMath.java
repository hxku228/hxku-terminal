package com.hxku_terminal.portfolio;

import java.math.BigDecimal;
import java.math.RoundingMode;

final class PositionMath {
    private PositionMath() {}

    static Pnl pnl(BigDecimal bought, BigDecimal sold, BigDecimal remaining, BigDecimal buyFees, BigDecimal sellFees) {
        if (bought == null || sold == null || remaining == null || buyFees == null || sellFees == null) {
            return new Pnl(null, null);
        }
        var cost = bought.add(buyFees);
        var profit = sold.add(remaining).subtract(cost).subtract(sellFees);
        return new Pnl(profit, cost.signum() == 0 ? null : profit.movePointRight(2).divide(cost, 8, RoundingMode.HALF_UP));
    }

    record Pnl(BigDecimal usd, BigDecimal percent) {}
}
