package com.hxku_terminal.analyzer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:analyzer;MODE=PostgreSQL",
    "spring.datasource.username=sa",
    "spring.datasource.password=",
    "analyzer.kafka-enabled=false"
})
@AutoConfigureMockMvc
@ActiveProfiles("demo")
class AnalyzerApplicationTests {
    private static final String MINT = "BSBkEGZfkitKTHVaC8VvCJ37Fj5r7XjssBeesic6mjwZ";
    private static final String POOL = "8P5BGPTwLDJC55Tua37C7yQiVM6WVXJw3LDetTjeAaxa";
    private static final Instant TIME = Instant.parse("2026-11-11T12:00:00Z");

    @Autowired MockMvc mvc;
    @Autowired AnalysisStore store;
    @MockitoBean JwtDecoder decoder;
    @MockitoBean MarketDataClient marketData;

    @Test
    void servesHealthAndRejectsUnauthorizedInvalidAndMissingTokens() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/analysis/" + MINT))
            .andExpect(status().isUnauthorized())
            .andExpect(content().contentTypeCompatibleWith("application/problem+json"));
        mvc.perform(get("/api/v1/analysis/invalid").with(jwt()))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.status").value(400));
        mvc.perform(get("/api/v1/analysis/11111111111111111111111111111111").with(jwt()))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.status").value(404));
        verifyNoInteractions(marketData);
    }

    @Test
    void combinesMarketDataWithAnalysisAndKeepsNewestLiquidity() throws Exception {
        store.process(new MarketEvent(UUID.randomUUID(), UUID.randomUUID(), MINT, POOL, TIME, false, null));
        var liquidity = new MarketEvent(UUID.randomUUID(), UUID.randomUUID(), MINT, POOL,
            TIME.plusSeconds(2), true, new BigDecimal("4000"));
        store.process(liquidity);
        var saved = store.find(MINT).orElseThrow();
        store.process(liquidity);
        store.process(new MarketEvent(UUID.randomUUID(), UUID.randomUUID(), MINT, POOL,
            TIME.plusSeconds(1), true, new BigDecimal("30000")));
        assertEquals(saved, store.find(MINT).orElseThrow());

        when(marketData.getToken(MINT, "token")).thenReturn(new MarketDataClient.MarketData(
            MINT, TIME, new BigDecimal("0.01"), null, null, null, List.of("meme")));
        mvc.perform(get("/api/v1/analysis/" + MINT).with(jwt()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.marketData.price").value(0.01))
            .andExpect(jsonPath("$.analysis.riskScore").value(20))
            .andExpect(jsonPath("$.poolAnalysis[0].liquidity").value(4000))
            .andExpect(jsonPath("$.poolAnalysis[0].dex").value("RAYDIUM"));

        when(marketData.getToken(MINT, "token")).thenThrow(new ResponseStatusException(
            HttpStatus.SERVICE_UNAVAILABLE, "Рыночные данные временно недоступны"));
        mvc.perform(get("/api/v1/analysis/" + MINT).with(jwt()))
            .andExpect(status().isServiceUnavailable())
            .andExpect(content().contentTypeCompatibleWith("application/problem+json"));
    }
}
