package com.hxku_terminal.gateway;

import static org.springframework.cloud.gateway.server.mvc.handler.GatewayRouterFunctions.route;
import static org.springframework.cloud.gateway.server.mvc.handler.HandlerFunctions.http;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.ServerResponse;

@Configuration
class GatewayRoutes {
    @Bean
    RouterFunction<ServerResponse> trackingRoutes(UpstreamServices services) {
        String wallets = "/api/v1/tracking/wallets";
        String calls = "/api/v1/tracking/calls";
        var tracking = http(services.tracking());
        return route("tracking")
            .GET(wallets, tracking)
            .POST(wallets, tracking)
            .GET(wallets + "/{id}", tracking)
            .PATCH(wallets + "/{id}", tracking)
            .DELETE(wallets + "/{id}", tracking)
            .GET(calls, tracking)
            .POST(calls, tracking)
            .DELETE(calls + "/{id}", tracking)
            .build();
    }

    @Bean
    RouterFunction<ServerResponse> portfolioRoutes(UpstreamServices services) {
        return route("portfolio").GET("/api/v1/positions", http(services.portfolio())).build();
    }

    @Bean
    RouterFunction<ServerResponse> marketDataRoutes(UpstreamServices services) {
        var marketData = http(services.marketData());
        return route("market-data")
            .GET("/api/v1/token/{mint}", marketData)
            .GET("/api/v1/pools", marketData)
            .build();
    }

    @Bean
    RouterFunction<ServerResponse> analyzerRoutes(UpstreamServices services) {
        return route("analyzer").GET("/api/v1/analysis/{mint}", http(services.analyzer())).build();
    }
}
