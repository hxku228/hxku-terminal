package com.hxku_terminal.analyzer;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

record MarketEvent(UUID eventId, UUID correlationId, String mint, String poolAddress,
                   Instant observedAt, boolean liquidityChanged, BigDecimal liquidityUsd) {}
