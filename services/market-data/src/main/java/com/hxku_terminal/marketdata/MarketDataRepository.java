package com.hxku_terminal.marketdata;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class MarketDataRepository {
    private final JdbcTemplate jdbc;

    public MarketDataRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public Optional<MarketData> findToken(String mint) {
        var rows = jdbc.query("SELECT * FROM tokens WHERE mint = ?", (rs, row) ->
            new MarketData(rs.getString("mint"), rs.getObject("updated_at", OffsetDateTime.class).toInstant(),
                rs.getBigDecimal("price"), rs.getBigDecimal("liquidity"), rs.getBigDecimal("volume24h"),
                rs.getBigDecimal("market_cap"), List.of(), rs.getString("symbol")), mint);
        if (rows.isEmpty()) return Optional.empty();
        var token = rows.get(0);
        var tags = jdbc.queryForList("SELECT tag FROM token_tags WHERE mint = ? ORDER BY tag", String.class, mint);
        return Optional.of(new MarketData(token.mint(), token.updatedAt(), token.price(),
                token.liquidity(), token.volume24h(), token.marketCap(), tags, token.symbol()));
    }

    public long countPools() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM pools", Long.class);
    }

    public List<Pool> findPools(int page, int size) {
        return jdbc.query("SELECT * FROM pools ORDER BY address LIMIT ? OFFSET ?", (rs, row) ->
            new Pool(rs.getString("address"), rs.getString("token_a"), rs.getString("token_b"),
                rs.getBigDecimal("liquidity"), rs.getString("dex")), size, (long) page * size);
    }
}
