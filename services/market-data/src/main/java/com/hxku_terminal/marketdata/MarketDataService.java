package com.hxku_terminal.marketdata;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional(readOnly = true)
public class MarketDataService {
    private final MarketDataRepository repository;

    public MarketDataService(MarketDataRepository repository) { this.repository = repository; }

    public MarketData token(String mint) {
        if (!MintAddress.isValid(mint)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Некорректный mint-адрес");
        }
        return repository.findToken(mint).orElseThrow(() ->
            new ResponseStatusException(HttpStatus.NOT_FOUND, "Токен или рыночные данные не найдены"));
    }

    public PagePool pools(int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Некорректные параметры пагинации");
        }
        long total = repository.countPools();
        long pages = total / size + (total % size == 0 ? 0 : 1);
        return new PagePool(repository.findPools(page, size), page, size, total, pages);
    }
}
