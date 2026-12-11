package com.hxku_terminal.marketdata;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

@Configuration
@Profile("demo")
public class DemoDataConfiguration {
    private static final String MINT = "BSBkEGZfkitKTHVaC8VvCJ37Fj5r7XjssBeesic6mjwZ";
    private static final String QUOTE_MINT = "Fjyq3ffGsQjb3YEvdPjQAZiCGCh1hYftWvhReL9f9BzT";
    private static final String POOL = "8P5BGPTwLDJC55Tua37C7yQiVM6WVXJw3LDetTjeAaxa";

    @Bean
    ApplicationRunner demoData(JdbcTemplate jdbc, MarketDataEvents events, TransactionTemplate transaction) {
        return args -> transaction.executeWithoutResult(status -> {
            var observedAt = OffsetDateTime.now();
            var price = new BigDecimal("0.00001234");
            var liquidity = new BigDecimal("30000");
            var correlationId = UUID.randomUUID();

            int newToken = jdbc.update("""
                INSERT INTO tokens (mint, updated_at, price, liquidity, volume24h, market_cap)
                VALUES (?, ?, ?, ?, 150000, 123400) ON CONFLICT (mint) DO NOTHING
                """, MINT, observedAt, price, liquidity);
            jdbc.update("UPDATE tokens SET symbol = 'MEME' WHERE mint = ? AND symbol IS NULL", MINT);
            jdbc.update("""
                INSERT INTO token_tags (mint, tag) VALUES (?, 'meme')
                ON CONFLICT (mint, tag) DO NOTHING
                """, MINT);
            int newPool = jdbc.update("""
                INSERT INTO pools (address, token_a, token_b, liquidity, dex)
                VALUES (?, ?, ?, ?, 'RAYDIUM') ON CONFLICT (address) DO NOTHING
                """, POOL, MINT, QUOTE_MINT, liquidity);

            if (newToken == 1) {
                events.tokenDiscovered(correlationId, MINT, POOL, observedAt.toInstant());
                events.priceObserved(correlationId, MINT, price, observedAt.toInstant());
            }
            if (newPool == 1) {
                events.liquidityChanged(correlationId, MINT, POOL, liquidity, observedAt.toInstant());
            }
        });
    }
}
