package com.hxku_terminal.marketdata;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class MarketDataService {
    private final MarketDataRepository repository;

    private final MarketDataCache cache;

    public MarketDataService(MarketDataRepository repository, MarketDataCache cache) {
        this.repository = repository;
        this.cache = cache;
    }

    public MarketData token(String mint) {
        if (!MintAddress.isValid(mint)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Некорректный mint-адрес");
        }
        var cached = cache.get(mint);
        if (cached.isPresent()) return cached.get();
        var token = repository.findToken(mint).orElseThrow(() ->
            new ResponseStatusException(HttpStatus.NOT_FOUND, "Токен или рыночные данные не найдены"));
        cache.put(token);
        return token;
    }

    @Transactional(readOnly = true)
    public PagePool pools(int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Некорректные параметры пагинации");
        }
        long total = repository.countPools();
        long pages = total / size + (total % size == 0 ? 0 : 1);
        return new PagePool(repository.findPools(page, size), page, size, total, pages);
    }
}
