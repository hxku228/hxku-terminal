package com.hxku_terminal.marketdata;

import org.springframework.web.bind.annotation.*;

@RestController
public class MarketDataController {
    private final MarketDataService service;

    public MarketDataController(MarketDataService service) { this.service = service; }

    @GetMapping({"/api/v1/token/{mint}", "/internal/v1/tokens/{mint}"})
    public MarketData token(@PathVariable String mint) { return service.token(mint); }

    @GetMapping("/api/v1/pools")
    public PagePool pools(@RequestParam(defaultValue = "0") int page,
                          @RequestParam(defaultValue = "20") int size) {
        return service.pools(page, size);
    }
}
