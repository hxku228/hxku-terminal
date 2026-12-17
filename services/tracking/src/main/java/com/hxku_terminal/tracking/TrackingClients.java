package com.hxku_terminal.tracking;

import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

@Component
class TrackingClients {
    private final RestClient marketData;
    private final RestClient trading;
    private final String tradingToken;

    TrackingClients(RestClient.Builder builder, @Value("${tracking.market-data-url}") String marketDataUrl,
                    @Value("${tracking.trading-url}") String tradingUrl,
                    @Value("${tracking.trading-service-token}") String tradingToken) {
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build());
        factory.setReadTimeout(Duration.ofSeconds(3));
        this.marketData = builder.clone().baseUrl(marketDataUrl).requestFactory(factory).build();
        this.trading = builder.clone().baseUrl(tradingUrl).requestFactory(factory).build();
        this.tradingToken = tradingToken;
    }

    TokenData token(String mint, String userToken) {
        try {
            var data = marketData.get().uri("/internal/v1/tokens/{mint}", mint)
                .headers(headers -> headers.setBearerAuth(userToken))
                .retrieve().body(TokenData.class);
            if (data == null || !mint.equals(data.mint())) {
                throw unavailable("Некорректный ответ market-data");
            }
            return data;
        } catch (RestClientResponseException exception) {
            throw upstreamError(exception, "Токен не найден", "Рыночные данные временно недоступны");
        } catch (RestClientException exception) {
            throw unavailable("Рыночные данные временно недоступны");
        }
    }

    void checkTradingWallet(UUID wallet, UUID user) {
        if (tradingToken.isBlank()) {
            throw unavailable("Не настроен сервисный токен для trading");
        }
        WalletInfo info;
        try {
            info = trading.get().uri(uri -> uri.path("/internal/v1/wallets/{wallet}/execution-info")
                .queryParam("userId", user).build(wallet))
                .headers(headers -> headers.setBearerAuth(tradingToken))
                .retrieve().body(WalletInfo.class);
        } catch (RestClientResponseException exception) {
            throw upstreamError(exception, "Торговый кошелёк не найден", "Проверка торгового кошелька временно недоступна");
        } catch (RestClientException exception) {
            throw unavailable("Проверка торгового кошелька временно недоступна");
        }
        if (info == null || !wallet.equals(info.walletId()) || !user.equals(info.userId())
                || info.canTrade() == null || info.balanceSol() == null) {
            throw unavailable("Некорректный ответ trading");
        }
        if (!info.canTrade()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Торговый кошелёк недоступен для исполнения");
        }
    }

    private static ResponseStatusException upstreamError(RestClientResponseException exception, String missing, String unavailable) {
        if (exception.getStatusCode().equals(HttpStatus.NOT_FOUND)) {
            return new ResponseStatusException(HttpStatus.NOT_FOUND, missing);
        }
        return unavailable(unavailable);
    }

    private static ResponseStatusException unavailable(String detail) {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, detail);
    }

    record TokenData(String mint, String symbol, BigDecimal price) {}
    private record WalletInfo(UUID walletId, UUID userId, Boolean canTrade, BigDecimal balanceSol) {}
}
