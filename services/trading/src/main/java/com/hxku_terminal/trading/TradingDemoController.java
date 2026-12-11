package com.hxku_terminal.trading;

import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("demo")
class TradingDemoController {
    private final CopyOrders orders;

    TradingDemoController(CopyOrders orders) {
        this.orders = orders;
    }

    @GetMapping("/internal/demo/orders/{intentId}")
    CopyOrders.OrderStatus get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID intentId) {
        UUID user;
        try {
            user = UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException | NullPointerException error) {
            throw new InvalidBearerTokenException("JWT subject must contain a user UUID");
        }
        return orders.status(user, intentId);
    }
}
