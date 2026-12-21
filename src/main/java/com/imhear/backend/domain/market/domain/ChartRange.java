package com.imhear.backend.domain.market.domain;

import static com.imhear.backend.domain.market.exception.ChartError.CHART_RANGE_INVALID;

import com.imhear.backend.global.error.BusinessException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;

public record ChartRange(LocalDate start, LocalDate end) {
    public static final int MAX_DAYS = 3660;

    public ChartRange {
        if (start.getYear() < 1000
                || end.getYear() > 9999
                || start.isAfter(end)
                || ChronoUnit.DAYS.between(start, end) >= MAX_DAYS) {
            throw new BusinessException(CHART_RANGE_INVALID);
        }
    }

    public static ChartRange parse(String start, String end) {
        try {
            return new ChartRange(LocalDate.parse(start), LocalDate.parse(end));
        } catch (DateTimeParseException e) {
            throw new BusinessException(CHART_RANGE_INVALID, e);
        }
    }
}
