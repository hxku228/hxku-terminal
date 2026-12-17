package com.hxku_terminal.marketdata;

import java.util.List;

public record PagePool(List<Pool> content, int page, int size,
                       long totalElements, long totalPages) {}
