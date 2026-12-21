package com.imhear.backend.domain.market.domain;

import static com.imhear.backend.domain.market.exception.ChartError.CHART_DATA_INVALID;

import com.imhear.backend.global.error.BusinessException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

public record DailyBar(LocalDate date, long open, long high, long low, long close, long volume, Instant fetchedAt) {
    public static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    public static final String SOURCE = "kiwoom-rest-daily";
    public static final String STATUS = "provisional";

    public DailyBar {
        if (date == null
                || fetchedAt == null
                || date.isAfter(fetchedAt.atZone(SEOUL).toLocalDate())
                || low <= 0
                || high > 999_999_999_999L
                || open < low
                || open > high
                || close < low
                || close > high
                || volume < 0) {
            throw new BusinessException(CHART_DATA_INVALID);
        }
    }
}
