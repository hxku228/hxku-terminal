package com.hxku_terminal.trading;

import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@Profile("demo")
class DemoWalletController {
    private final DemoWallets wallets;

    DemoWalletController(DemoWallets wallets) {
        this.wallets = wallets;
    }

    @PostMapping("/internal/demo/trading-wallets")
    @ResponseStatus(HttpStatus.CREATED)
    DemoWallets.WalletInfo create(@AuthenticationPrincipal Jwt jwt) {
        try {
            return wallets.create(UUID.fromString(jwt.getSubject()));
        } catch (IllegalArgumentException | NullPointerException error) {
            throw new InvalidBearerTokenException("JWT subject must contain a user UUID");
        }
    }

    @GetMapping("/internal/v1/wallets/{id}/execution-info")
    DemoWallets.WalletInfo executionInfo(@PathVariable UUID id, @RequestParam UUID userId) {
        return wallets.find(id, userId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Торговый кошелёк не найден"));
    }
}
