package com.hxku_terminal.analyzer;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
class AnalysisStore {
    private static final Logger log = LoggerFactory.getLogger(AnalysisStore.class);
    private static final String DEMO_MINT = "BSBkEGZfkitKTHVaC8VvCJ37Fj5r7XjssBeesic6mjwZ";
    private static final String DEMO_POOL = "8P5BGPTwLDJC55Tua37C7yQiVM6WVXJw3LDetTjeAaxa";
    private static final RiskScoring.Signals DEMO_SIGNALS = new RiskScoring.Signals(
        new BigDecimal("4.5"), new BigDecimal("23.7"), new BigDecimal("12.3"), false);

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final boolean demo;

    AnalysisStore(JdbcTemplate jdbc, ObjectMapper mapper, Environment env) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.demo = env.acceptsProfiles(Profiles.of("demo"));
    }

    @Transactional
    public void process(MarketEvent event) {
        int inserted = jdbc.update("INSERT INTO processed_market_events (event_id) VALUES (?) ON CONFLICT DO NOTHING",
            event.eventId());
        if (inserted == 0) {
            return;
        }
        jdbc.update("INSERT INTO token_analysis (mint) VALUES (?) ON CONFLICT DO NOTHING", event.mint());
        // Serialize updates to the same token even if discovery and liquidity arrive in different orders.
        jdbc.queryForObject("SELECT mint FROM token_analysis WHERE mint = ? FOR UPDATE", String.class, event.mint());

        if (event.liquidityChanged() && !savePoolObservation(event)) {
            return;
        }
        jdbc.update("UPDATE token_analysis SET snapshot = ? WHERE mint = ?", encode(calculate(event.mint())), event.mint());
        log.debug("Updated analysis for mint {} after event {} (correlation {})",
            event.mint(), event.eventId(), event.correlationId());
    }

    public Optional<AnalysisSnapshot> find(String mint) {
        return jdbc.query("SELECT snapshot FROM token_analysis WHERE mint = ? AND snapshot IS NOT NULL",
            (row, index) -> decode(row.getString("snapshot")), mint).stream().findFirst();
    }

    private boolean savePoolObservation(MarketEvent event) {
        var observedAt = event.observedAt().atOffset(ZoneOffset.UTC);
        int updated = jdbc.update("""
            UPDATE pool_observations SET observed_at = ?, liquidity = ?
            WHERE mint = ? AND address = ? AND observed_at < ?
            """, observedAt, event.liquidityUsd(), event.mint(), event.poolAddress(), observedAt);
        return updated == 1 || jdbc.update("""
            INSERT INTO pool_observations (mint, address, observed_at, liquidity)
            VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING
            """, event.mint(), event.poolAddress(), observedAt, event.liquidityUsd()) == 1;
    }

    private AnalysisSnapshot calculate(String mint) {
        var analyzedAt = Instant.now();
        if (!demo || !DEMO_MINT.equals(mint)) {
            return new AnalysisSnapshot(new AnalysisSnapshot.TokenAnalysis(
                analyzedAt, null, null, null, null, null), List.of());
        }

        var pools = jdbc.query("SELECT liquidity FROM pool_observations WHERE mint = ? AND address = ?",
            (row, index) -> new AnalysisSnapshot.PoolAnalysis(DEMO_POOL, row.getBigDecimal("liquidity"),
                BigDecimal.valueOf(90), "RAYDIUM"), mint, DEMO_POOL);
        BigDecimal liquidity = pools.isEmpty() ? null : pools.get(0).liquidity();
        return new AnalysisSnapshot(new AnalysisSnapshot.TokenAnalysis(
            analyzedAt, RiskScoring.score(DEMO_SIGNALS, liquidity), DEMO_SIGNALS.devHoldingPercent(),
            DEMO_SIGNALS.top10HoldersPercent(), DEMO_SIGNALS.bundleHoldingPercent(),
            DEMO_SIGNALS.freezeAuthorityEnabled()), pools);
    }

    private String encode(AnalysisSnapshot snapshot) {
        try {
            return mapper.writeValueAsString(snapshot);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Cannot serialize token analysis", exception);
        }
    }

    private AnalysisSnapshot decode(String snapshot) {
        try {
            return mapper.readValue(snapshot, AnalysisSnapshot.class);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Cannot read token analysis", exception);
        }
    }
}
