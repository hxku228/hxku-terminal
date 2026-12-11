package com.hxku_terminal.marketdata;

import java.math.BigDecimal;

public record Pool(String address, String tokenA, String tokenB,
                   BigDecimal liquidity, String dex) {}
