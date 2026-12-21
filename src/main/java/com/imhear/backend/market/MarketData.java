package com.imhear.backend.market;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.imhear.backend.domain.market.domain.PreviousClose;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class MarketData {
    private MarketData() {}

    public record ApiError(String code, String message) {}

    public enum PreviousCloseStatus {
        AVAILABLE,
        MISSING,
        UNAVAILABLE,
        INVALID,
        NOT_APPLICABLE
    }

    public record QuoteChange(
            @Schema(description = "직전 거래일 종가(원)", nullable = true) String previousClose,
            @Schema(description = "종가 기준 거래일(KST)", nullable = true) LocalDate previousCloseDate,
            @Schema(description = "현재가 - 전일 종가(원)", nullable = true) String changeAmount,
            @Schema(description = "전일 대비 등락률(%, 소수점 둘째 자리 HALF_UP)", nullable = true) String changeRate,
            @Schema(description = "반올림 전 가격 차이의 방향", nullable = true) PreviousClose.Direction direction,
            @Schema(description = "전일 종가 조회 상태. 현재가의 status와 별개") PreviousCloseStatus previousCloseStatus) {
        static QuoteChange absent(PreviousCloseStatus status) {
            return new QuoteChange(null, null, null, null, null, status);
        }
    }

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
        Quote withChange(QuoteChange comparison) {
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
                    status,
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
