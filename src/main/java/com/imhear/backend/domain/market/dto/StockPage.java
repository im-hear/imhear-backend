package com.imhear.backend.domain.market.dto;

import java.util.List;

public record StockPage(List<StockRow> items, long total, int page, int size) {
    public record StockRow(String symbol, String name, String market) {}
}
