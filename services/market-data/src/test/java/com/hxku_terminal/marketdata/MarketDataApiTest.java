package com.hxku_terminal.marketdata;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.mockito.Mockito.*;

@SpringBootTest(properties = {
    "market-data.outbox.enabled=false",
    "spring.datasource.url=${TEST_DB_URL:jdbc:h2:mem:marketdata;MODE=PostgreSQL;DB_CLOSE_DELAY=-1}",
    "spring.datasource.username=${TEST_DB_USER:sa}", "spring.datasource.password=${TEST_DB_PASSWORD:}"
})
@AutoConfigureMockMvc
class MarketDataApiTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    // JWT verification is mocked here; real signature verification uses the configured issuer.
    @MockitoBean JwtDecoder decoder;
    @MockitoBean MarketDataCache cache;
    private static final String MINT = "BSBkEGZfkitKTHVaC8VvCJ37Fj5r7XjssBeesic6mjwZ";

    @Test
    void publicAndInternalEndpointsReturnStoredDataIncludingNulls() throws Exception {
        jdbc.update("DELETE FROM token_tags");
        jdbc.update("DELETE FROM tokens");
        jdbc.update("INSERT INTO tokens (mint, updated_at, price, symbol) VALUES (?, CURRENT_TIMESTAMP, ?, 'MEME')", MINT, 0.25);
        jdbc.update("INSERT INTO token_tags VALUES (?, ?)", MINT, "meme");
        for (String path : new String[]{"/api/v1/token/", "/internal/v1/tokens/"}) {
            mvc.perform(get(path + MINT).with(jwt())).andExpect(status().isOk())
                .andExpect(jsonPath("$.mint").value(MINT)).andExpect(jsonPath("$.price").value(0.25))
                .andExpect(jsonPath("$.tags[0]").value("meme"))
                .andExpect(jsonPath("$.symbol").value("MEME"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"liquidity\":null")));
        }
    }

    @Test
    void paginationHasStableOrderAndEmptyOutOfRangePage() throws Exception {
        jdbc.update("DELETE FROM pools");
        jdbc.update("INSERT INTO pools VALUES ('b', ?, ?, 20, 'ORCA')", MINT, MINT);
        jdbc.update("INSERT INTO pools VALUES ('a', ?, ?, NULL, 'RAYDIUM')", MINT, MINT);
        mvc.perform(get("/api/v1/pools?size=1").with(jwt())).andExpect(status().isOk())
            .andExpect(jsonPath("$.content[0].address").value("a"))
            .andExpect(jsonPath("$.totalElements").value(2)).andExpect(jsonPath("$.totalPages").value(2));
        mvc.perform(get("/api/v1/pools?page=2&size=1").with(jwt())).andExpect(status().isOk())
            .andExpect(jsonPath("$.content").isEmpty());
    }

    @Test
    void invalidInputAndMissingTokenUseProblemDetails() throws Exception {
        mvc.perform(get("/api/v1/token/invalid").with(jwt())).andExpect(status().isBadRequest())
            .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
            .andExpect(jsonPath("$.type").value("about:blank")).andExpect(jsonPath("$.detail").isString());
        mvc.perform(get("/api/v1/token/11111111111111111111111111111111").with(jwt()))
            .andExpect(status().isNotFound());
        for (String query : new String[]{"size=101", "page=-1", "size=abc"}) {
            mvc.perform(get("/api/v1/pools?" + query).with(jwt())).andExpect(status().isBadRequest());
        }
    }

    @Test
    void authenticationIsRequiredForPublicAndInternalData() throws Exception {
        for (String path : new String[]{"/api/v1/pools", "/internal/v1/tokens/" + MINT}) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.status").value(401));
        }
        when(decoder.decode("invalid")).thenThrow(new BadJwtException("Invalid token"));
        mvc.perform(get("/api/v1/pools").header("Authorization", "Bearer invalid"))
            .andExpect(status().isUnauthorized());
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }
}
