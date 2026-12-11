package com.hxku_terminal.marketdata;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MarketDataServiceTest {
    @Test
    void accepts32ByteBase58Address() {
        assertTrue(MintAddress.isValid("BSBkEGZfkitKTHVaC8VvCJ37Fj5r7XjssBeesic6mjwZ"));
        assertTrue(MintAddress.isValid("11111111111111111111111111111111"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"invalid", "00000000000000000000000000000000", "11111111111111111111111111111111111", "zzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzz"})
    void rejectsMalformedAddressesBeforeDatabaseAccess(String mint) {
        var repository = mock(MarketDataRepository.class);
        var error = assertThrows(ResponseStatusException.class, () -> new MarketDataService(repository, mock(MarketDataCache.class)).token(mint));
        assertEquals(400, error.getStatusCode().value());
        verifyNoInteractions(repository);
    }

    @ParameterizedTest
    @CsvSource({"0,20,0", "1,20,1", "20,20,1", "21,20,2"})
    void roundsPageCountUp(long total, int size, long pages) {
        var repository = mock(MarketDataRepository.class);
        when(repository.countPools()).thenReturn(total);
        when(repository.findPools(0, size)).thenReturn(List.of());
        assertEquals(pages, new MarketDataService(repository, mock(MarketDataCache.class)).pools(0, size).totalPages());
    }

    @ParameterizedTest
    @CsvSource({"-1,20", "0,0", "0,101"})
    void rejectsInvalidPagination(int page, int size) {
        var repository = mock(MarketDataRepository.class);
        assertThrows(ResponseStatusException.class, () -> new MarketDataService(repository, mock(MarketDataCache.class)).pools(page,size));
        verifyNoInteractions(repository);
    }
}
