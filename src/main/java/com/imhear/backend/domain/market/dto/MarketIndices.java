package com.imhear.backend.domain.market.dto;

import java.time.Instant;
import java.util.List;

public record MarketIndices(List<Index> indices) {
    public record Index(String code, String value, String changeRate, Instant asOf) {}
}
