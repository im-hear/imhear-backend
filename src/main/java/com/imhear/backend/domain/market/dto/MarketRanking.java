package com.imhear.backend.domain.market.dto;

import java.time.Instant;
import java.util.List;

public record MarketRanking(List<Row> rows) {
    public record Row(
            String symbol,
            String price,
            String changeRate,
            String turnover,
            String volume,
            String marketCap,
            Instant asOf,
            String status) {}
}
