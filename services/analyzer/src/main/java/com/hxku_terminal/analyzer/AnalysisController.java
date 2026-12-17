package com.hxku_terminal.analyzer;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
class AnalysisController {
    private final AnalysisStore store;
    private final MarketDataClient marketData;

    AnalysisController(AnalysisStore store, MarketDataClient marketData) {
        this.store = store;
        this.marketData = marketData;
    }

    @GetMapping("/api/v1/analysis/{mint}")
    FullTokenAnalysis get(@PathVariable String mint, @AuthenticationPrincipal Jwt jwt) {
        if (!MintAddress.isValid(mint)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Некорректный mint-адрес");
        }
        var stored = store.find(mint).orElseThrow(() ->
            new ResponseStatusException(HttpStatus.NOT_FOUND, "Токен или готовый анализ не найден"));
        return new FullTokenAnalysis(mint, marketData.getToken(mint, jwt.getTokenValue()),
            stored.analysis(), stored.poolAnalysis());
    }

    record FullTokenAnalysis(String mint, MarketDataClient.MarketData marketData,
                             AnalysisSnapshot.TokenAnalysis analysis,
                             List<AnalysisSnapshot.PoolAnalysis> poolAnalysis) {}
}
