package com.hxku_terminal.analyzer;

import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

@Component
class MarketDataClient {
    private final RestClient client;

    MarketDataClient(RestClient.Builder builder, @Value("${analyzer.market-data-url}") String baseUrl) {
        var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
        var requestFactory = new JdkClientHttpRequestFactory(http);
        requestFactory.setReadTimeout(Duration.ofSeconds(3));
        this.client = builder.baseUrl(baseUrl).requestFactory(requestFactory).build();
    }

    MarketData getToken(String mint, String token) {
        try {
            var marketData = client.get().uri("/internal/v1/tokens/{mint}", mint)
                .headers(headers -> headers.setBearerAuth(token))
                .retrieve().body(MarketData.class);
            if (marketData == null || !mint.equals(marketData.mint())
                    || marketData.updatedAt() == null || marketData.tags() == null) {
                throw unavailable();
            }
            return marketData;
        } catch (RestClientResponseException exception) {
            if (exception.getStatusCode().equals(HttpStatus.NOT_FOUND)) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Токен или готовый анализ не найден");
            }
            throw unavailable();
        } catch (RestClientException exception) {
            throw unavailable();
        }
    }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Рыночные данные временно недоступны");
    }

    record MarketData(String mint, Instant updatedAt, BigDecimal price, BigDecimal liquidity,
                      BigDecimal volume24h, BigDecimal marketCap, List<String> tags) {}
}
