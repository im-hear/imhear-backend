package com.imhear.backend.domain.market.dto;

import com.imhear.backend.domain.market.domain.ChartInterval;
import com.imhear.backend.domain.market.domain.DailyBar;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record ChartResponse(
        int schemaVersion,
        String dataset,
        String symbol,
        ChartInterval interval,
        LocalDate start,
        LocalDate end,
        String currency,
        boolean adjusted,
        String source,
        String coverage,
        List<Bar> bars) {
    @Schema(name = "PeriodChartBar")
    public record Bar(
            LocalDate startDate,
            LocalDate endDate,
            String open,
            String high,
            String low,
            String close,
            long volume,
            int observedDays,
            @Schema(description = "조회 범위가 달력상 집계 구간을 잘랐는지 여부") boolean partial,
            @Schema(description = "한국 시간 기준 아직 마지막 날짜가 지나지 않은 구간") boolean inProgress,
            String status,
            Instant fetchedAt) {
        public static Bar from(ChartInterval.Candle c) {
            return new Bar(
                    c.startDate(),
                    c.endDate(),
                    Long.toString(c.open()),
                    Long.toString(c.high()),
                    Long.toString(c.low()),
                    Long.toString(c.close()),
                    c.volume(),
                    c.observedDays(),
                    c.partial(),
                    c.inProgress(),
                    DailyBar.STATUS,
                    c.fetchedAt());
        }
    }
}
