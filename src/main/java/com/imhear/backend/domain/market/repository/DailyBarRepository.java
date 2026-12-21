package com.imhear.backend.domain.market.repository;

import static com.imhear.backend.domain.market.exception.ChartError.CHART_DATA_INVALID;

import com.imhear.backend.domain.market.domain.ChartRange;
import com.imhear.backend.domain.market.domain.DailyBar;
import com.imhear.backend.global.error.BusinessException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;

public class DailyBarRepository {
    private final JdbcTemplate jdbc;

    public DailyBarRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<DailyBar> find(String dataset, String symbol, ChartRange range) {
        return jdbc.query(
                """
            SELECT dataset, symbol, business_date, open_price, high_price, low_price, close_price,
                   volume, fetched_at, source, status
            FROM market_rest_daily_bars
            WHERE dataset = ? AND symbol = ? AND business_date BETWEEN ? AND ? AND adjusted = 0
            ORDER BY business_date LIMIT ?
            """,
                (rs, index) -> {
                    // MySQL의 문자열 비교 설정과 무관하게 원천 식별자를 정확히 대조한다.
                    if (!dataset.equals(rs.getString("dataset"))
                            || !symbol.equals(rs.getString("symbol"))
                            || !DailyBar.SOURCE.equals(rs.getString("source"))
                            || !DailyBar.STATUS.equals(rs.getString("status"))) {
                        throw new BusinessException(CHART_DATA_INVALID);
                    }
                    return new DailyBar(
                            rs.getObject("business_date", LocalDate.class),
                            rs.getLong("open_price"),
                            rs.getLong("high_price"),
                            rs.getLong("low_price"),
                            rs.getLong("close_price"),
                            rs.getLong("volume"),
                            rs.getObject("fetched_at", LocalDateTime.class).toInstant(ZoneOffset.UTC));
                },
                dataset,
                symbol,
                range.start(),
                range.end(),
                ChartRange.MAX_DAYS + 1);
    }
}
