package com.imhear.backend.market;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.imhear.backend.domain.market.dto.QuoteChange;
import io.swagger.v3.oas.annotations.media.Schema;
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
            @JsonUnwrapped QuoteChange change,
            Instant chartAsOf,
            @Schema(
                            description = "원천 Tick ID. 기존 eventId와 같으며 quote.updated envelope ID와 다릅니다. REST는 null.",
                            nullable = true)
                    String sourceEventId,
            @Schema(
                            description =
                                    "같은 dataset/symbol에서 문자열로 비교하는 UTC 마이크로초 시각+누적량 36자리. REST 및 누적량 없는 기존 KIS는 null.",
                            nullable = true,
                            example = "202612070000010000000000000000000103")
                    String orderKey) {
        Quote withChange(QuoteChange comparison, String currentStatus) {
            return new Quote(
                    schemaVersion,
                    dataset,
                    symbol,
                    price,
                    currency,
                    asOf,
                    receivedAt,
                    eventId,
                    source,
                    currentStatus,
                    coverage,
                    sample,
                    maxAgeSeconds,
                    policyVersion,
                    comparison,
                    chartAsOf,
                    sourceEventId,
                    orderKey);
        }
    }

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
