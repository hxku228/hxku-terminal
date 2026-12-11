package com.hxku_terminal.gateway;

import static org.springframework.cloud.gateway.server.mvc.filter.BeforeFilterFunctions.setPath;
import static org.springframework.cloud.gateway.server.mvc.handler.GatewayRouterFunctions.route;
import static org.springframework.cloud.gateway.server.mvc.handler.HandlerFunctions.http;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.ServerResponse;

@Configuration
@Profile("demo")
class DemoRoutes {
    @Bean
    RouterFunction<ServerResponse> demoTradingWallet(UpstreamServices services) {
        return route("demo-trading-wallet")
            .POST("/api/v1/demo/trading-wallets", http(services.trading()))
            .before(setPath("/internal/demo/trading-wallets"))
            .build();
    }

    @Bean
    RouterFunction<ServerResponse> demoCopyWallet(UpstreamServices services) {
        return route("demo-copy-wallet")
            .PUT("/api/v1/demo/wallets/{id}/copy-wallet", http(services.tracking()))
            .before(setPath("/internal/demo/wallets/{id}/copy-wallet"))
            .build();
    }

    @Bean
    RouterFunction<ServerResponse> demoSwap(UpstreamServices services) {
        return route("demo-swap")
            .POST("/api/v1/demo/swaps", http(services.tracking()))
            .before(setPath("/internal/demo/swaps"))
            .build();
    }

    @Bean
    RouterFunction<ServerResponse> demoPrice(UpstreamServices services) {
        return route("demo-price")
            .POST("/api/v1/demo/prices", http(services.tracking()))
            .before(setPath("/internal/demo/prices"))
            .build();
    }

    @Bean
    RouterFunction<ServerResponse> demoSaga(UpstreamServices services) {
        return route("demo-saga")
            .GET("/api/v1/demo/sagas/{intentId}", http(services.tracking()))
            .before(setPath("/internal/demo/sagas/{intentId}"))
            .build();
    }

    @Bean
    RouterFunction<ServerResponse> demoOrder(UpstreamServices services) {
        return route("demo-order")
            .GET("/api/v1/demo/orders/{intentId}", http(services.trading()))
            .before(setPath("/internal/demo/orders/{intentId}"))
            .build();
    }
}
