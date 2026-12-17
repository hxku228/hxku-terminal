package com.hxku_terminal.marketdata;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record MarketData(String mint, Instant updatedAt, BigDecimal price,
                         BigDecimal liquidity, BigDecimal volume24h,
                         BigDecimal marketCap, List<String> tags, String symbol) {}
