package com.imhear.backend.domain.market.domain;

import static com.imhear.backend.domain.market.exception.ChartError.CHART_DATA_INVALID;

import com.imhear.backend.global.error.BusinessException;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;

public enum ChartInterval {
    DAY,
    WEEK,
    MONTH;

    public record Candle(
            LocalDate startDate,
            LocalDate endDate,
            long open,
            long high,
            long low,
            long close,
            long volume,
            int observedDays,
            boolean partial,
            boolean inProgress,
            Instant fetchedAt) {}

    private LocalDate firstDay(LocalDate day) {
        return switch (this) {
            case DAY -> day;
            case WEEK -> day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            case MONTH -> day.withDayOfMonth(1);
        };
    }

    private LocalDate lastDay(LocalDate first) {
        return switch (this) {
            case DAY -> first;
            case WEEK -> first.plusDays(6);
            case MONTH -> first.with(TemporalAdjusters.lastDayOfMonth());
        };
    }

    // 거래일이 없는 구간은 만들지 않는다. 관측일 수와 요청 경계로 잘린 여부는 별개다.
    public List<Candle> aggregate(List<DailyBar> rows, ChartRange range, LocalDate today) {
        List<Candle> result = new ArrayList<>();
        LocalDate previous = null;
        int i = 0;
        while (i < rows.size()) {
            DailyBar first = rows.get(i);
            LocalDate from = firstDay(first.date());
            LocalDate to = lastDay(from);
            long high = first.high(), low = first.low(), volume = 0;
            Instant latest = first.fetchedAt();
            int begin = i;
            while (i < rows.size() && !rows.get(i).date().isAfter(to)) {
                DailyBar row = rows.get(i++);
                if ((previous != null && !row.date().isAfter(previous))
                        || row.date().isBefore(range.start())
                        || row.date().isAfter(range.end())
                        || row.date().isAfter(today)) {
                    throw new BusinessException(CHART_DATA_INVALID);
                }
                previous = row.date();
                high = Math.max(high, row.high());
                low = Math.min(low, row.low());
                try {
                    volume = Math.addExact(volume, row.volume());
                } catch (ArithmeticException e) {
                    throw new BusinessException(CHART_DATA_INVALID, e);
                }
                if (row.fetchedAt().isAfter(latest)) latest = row.fetchedAt();
            }
            boolean left = from.isBefore(range.start());
            boolean right = to.isAfter(range.end());
            result.add(new Candle(
                    left ? range.start() : from,
                    right ? range.end() : to,
                    first.open(),
                    high,
                    low,
                    rows.get(i - 1).close(),
                    volume,
                    i - begin,
                    left || right,
                    !to.isBefore(today),
                    latest));
        }
        return List.copyOf(result);
    }
}
