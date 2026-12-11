package com.hxku_terminal.portfolio;

import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.web.bind.annotation.*;

@RestController
@Profile("demo")
class PositionController {
    private final PositionLedger ledger;

    PositionController(PositionLedger ledger) {
        this.ledger = ledger;
    }

    @GetMapping("/api/v1/positions")
    PositionLedger.PositionPage positions(@AuthenticationPrincipal Jwt jwt, @RequestParam UUID walletId,
            @RequestParam(required = false) String status, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        UUID user;
        try {
            user = UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException | NullPointerException error) {
            throw new InvalidBearerTokenException("JWT subject must contain a user UUID");
        }
        return ledger.list(user, walletId, status, page, size);
    }
}
