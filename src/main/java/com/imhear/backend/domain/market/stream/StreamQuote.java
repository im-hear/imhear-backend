package com.imhear.backend.domain.market.stream;

import com.imhear.backend.domain.market.dto.MarketData;
import com.imhear.backend.domain.market.events.QuoteEvent;
import java.time.Clock;
import java.time.Instant;

public record StreamQuote(
        int schemaVersion,
        String dataset,
        String symbol,
        String price,
        String currency,
        Instant asOf,
        Instant receivedAt,
        String sourceEventId,
        String orderKey,
        String source,
        String status,
        boolean sample,
        long maxAgeSeconds,
        String coverage) {
    public static StreamQuote snapshot(MarketData.Quote q) {
        if (q.orderKey() == null
                || q.sourceEventId() == null
                || q.asOf() == null
                || !q.source().equals("kiwoom-ticks")) {
            throw new StreamFailure("STREAM_SNAPSHOT_UNORDERED");
        }
        return new StreamQuote(
                q.schemaVersion(),
                q.dataset(),
                q.symbol(),
                q.price(),
                q.currency(),
                q.asOf(),
                q.receivedAt(),
                q.sourceEventId(),
                q.orderKey(),
                q.source(),
                q.status(),
                q.sample(),
                q.maxAgeSeconds(),
                q.coverage());
    }

    public static StreamQuote event(QuoteEvent q, long maxAgeSeconds, Clock clock) {
        String status = q.sample()
                ? "sample"
                : q.asOf().isAfter(clock.instant())
                        ? "future"
                        : q.asOf().isBefore(clock.instant().minusSeconds(maxAgeSeconds)) ? "stale" : "fresh";
        return new StreamQuote(
                1,
                q.dataset(),
                q.symbol(),
                q.price(),
                "KRW",
                q.asOf(),
                q.receivedAt(),
                q.sourceEventId(),
                q.orderKey(),
                "kiwoom-ticks",
                status,
                q.sample(),
                maxAgeSeconds,
                "unknown");
    }

    boolean sameValue(StreamQuote other) {
        return dataset.equals(other.dataset)
                && symbol.equals(other.symbol)
                && price.equals(other.price)
                && sourceEventId.equals(other.sourceEventId)
                && asOf.equals(other.asOf)
                && receivedAt.equals(other.receivedAt);
    }
}
