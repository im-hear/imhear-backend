package com.imhear.backend.market;

import java.time.Instant;
import java.util.List;

public final class MarketData {
    private MarketData() {}

    public record ApiError(String code, String message) {}

    public record Quote(
            int schemaVersion,
            String dataset,
            String symbol,
            String price,
            String currency,
            Instant asOf,
            Instant receivedAt,
            String eventId,
            String source,
            String status,
            String coverage,
            boolean sample,
            long maxAgeSeconds,
            String policyVersion,
            String previousClose,
            Instant chartAsOf,
            String sourceEventId,
            String orderKey) {}

    public record Bar(
            Instant start,
            int intervalSeconds,
            String open,
            String high,
            String low,
            String close,
            long volume,
            String revision,
            int observedMinutes,
            String source,
            String status,
            String coverage) {}

    public record Bars(
            int schemaVersion,
            String dataset,
            String symbol,
            Instant start,
            Instant end,
            int intervalMinutes,
            String source,
            String coverage,
            boolean sample,
            List<Bar> bars) {}
}
