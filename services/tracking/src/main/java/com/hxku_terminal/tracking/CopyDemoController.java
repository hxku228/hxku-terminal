package com.hxku_terminal.tracking;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@Profile("demo")
@RequestMapping("/internal/demo")
class CopyDemoController {
    private final CopySaga saga;

    CopyDemoController(CopySaga saga) {
        this.saga = saga;
    }

    @PostMapping("/swaps")
    @ResponseStatus(HttpStatus.ACCEPTED)
    CopySaga.TriggerResult swap(@AuthenticationPrincipal Jwt jwt, @RequestBody Swap swap) {
        if (swap.trackedWalletId() == null || !SolanaAddress.isValid(swap.mint())
                || swap.signature() == null || !swap.signature().matches("[1-9A-HJ-NP-Za-km-z]{64,88}")
                || swap.instructionIndex() == null || swap.instructionIndex() < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Некорректная операция кошелька");
        }
        return saga.sourceSwap(TrackedWalletController.userId(jwt), swap.trackedWalletId(), swap.mint(),
            swap.signature(), swap.instructionIndex());
    }

    @GetMapping("/sagas/{intentId}")
    CopySaga.SagaStatus status(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID intentId) {
        return saga.status(TrackedWalletController.userId(jwt), intentId);
    }

    @PostMapping("/prices")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void price(@AuthenticationPrincipal Jwt jwt, @RequestBody Price price) {
        if (!SolanaAddress.isValid(price.mint()) || price.priceUsd() == null || price.priceUsd().signum() <= 0
                || price.priceUsd().scale() > 18 || price.priceUsd().precision() - (long) price.priceUsd().scale() > 20
                || price.observedAt() == null || price.observedAt().isAfter(Instant.now())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Некорректное наблюдение цены");
        }
        saga.demoPrice(TrackedWalletController.userId(jwt), price.mint(), price.priceUsd(), price.observedAt());
    }

    private record Swap(UUID trackedWalletId, String mint, String signature, Integer instructionIndex) {}
    private record Price(String mint, BigDecimal priceUsd, Instant observedAt) {}
}
