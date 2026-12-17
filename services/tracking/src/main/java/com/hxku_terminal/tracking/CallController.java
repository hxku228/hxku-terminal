package com.hxku_terminal.tracking;

import static com.hxku_terminal.tracking.TrackedWalletController.userId;
import static com.hxku_terminal.tracking.TrackedWalletController.uuidParameter;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/tracking/calls")
class CallController {
    private final CallService calls;

    CallController(CallService calls) {
        this.calls = calls;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    CallService.Call publish(@AuthenticationPrincipal Jwt jwt, @RequestHeader("Idempotency-Key") String key,
                             @RequestBody JsonNode body) {
        return calls.publish(userId(jwt), uuidParameter(key, "Idempotency-Key"), body, jwt.getTokenValue());
    }

    @GetMapping
    CallService.CallPage list(@AuthenticationPrincipal Jwt jwt, @RequestParam(defaultValue = "0") int page,
                              @RequestParam(defaultValue = "20") int size) {
        userId(jwt);
        return calls.list(page, size);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable String id) {
        calls.delete(userId(jwt), uuidParameter(id, "id"));
    }
}
