package com.hxku_terminal.tracking;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/tracking/wallets")
class TrackedWalletController {
    private final TrackedWalletService wallets;

    TrackedWalletController(TrackedWalletService wallets) {
        this.wallets = wallets;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    TrackedWallet create(@AuthenticationPrincipal Jwt jwt, @RequestHeader("Idempotency-Key") String key,
                         @RequestBody JsonNode request) {
        return wallets.create(userId(jwt), uuidParameter(key, "Idempotency-Key"), request);
    }

    @GetMapping
    TrackedWallet.Page list(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) String page,
                            @RequestParam(required = false) String size) {
        try {
            return wallets.list(userId(jwt), page == null ? 0 : Integer.parseInt(page),
                size == null ? 20 : Integer.parseInt(size));
        } catch (NumberFormatException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Некорректные параметры пагинации");
        }
    }

    @GetMapping("/{id}")
    TrackedWallet get(@AuthenticationPrincipal Jwt jwt, @PathVariable String id) {
        return wallets.get(userId(jwt), uuidParameter(id, "id"));
    }

    @PatchMapping("/{id}")
    TrackedWallet update(@AuthenticationPrincipal Jwt jwt, @PathVariable String id, @RequestBody JsonNode request) {
        return wallets.update(userId(jwt), uuidParameter(id, "id"), request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void remove(@AuthenticationPrincipal Jwt jwt, @PathVariable String id) {
        wallets.remove(userId(jwt), uuidParameter(id, "id"));
    }

    private static UUID userId(Jwt jwt) {
        try {
            return parseUuid(jwt.getSubject());
        } catch (IllegalArgumentException exception) {
            throw new InvalidBearerTokenException("JWT subject must contain a user UUID");
        }
    }

    private static UUID uuidParameter(String value, String name) {
        try {
            return parseUuid(value);
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, name + " должен быть UUID");
        }
    }

    private static UUID parseUuid(String value) {
        if (value == null || value.length() != 36) {
            throw new IllegalArgumentException("Expected UUID");
        }
        UUID parsed = UUID.fromString(value);
        if (!parsed.toString().equalsIgnoreCase(value)) {
            throw new IllegalArgumentException("Expected canonical UUID");
        }
        return parsed;
    }
}
