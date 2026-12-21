package com.imhear.backend.domain.market.service;

import static com.imhear.backend.domain.market.exception.ChartError.CHART_SOURCE_DISABLED;

import com.imhear.backend.domain.market.config.MarketSettings;
import com.imhear.backend.domain.market.domain.*;
import com.imhear.backend.domain.market.dto.ChartResponse;
import com.imhear.backend.domain.market.repository.DailyBarRepository;
import com.imhear.backend.global.error.BusinessException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Optional;
import org.springframework.stereotype.Service;

@Service
public class ChartService {
    private final Optional<DailyBarRepository> repository;
    private final MarketSettings settings;
    private final Clock clock;

    public ChartService(Optional<DailyBarRepository> repository, MarketSettings settings, Clock clock) {
        this.repository = repository;
        this.settings = settings;
        this.clock = clock;
    }

    public ChartResponse chart(String symbol, ChartInterval interval, ChartRange range) {
        String dataset = settings.dataset();
        if (!dataset.startsWith("live-kiwoom-") || repository.isEmpty()) {
            throw new BusinessException(CHART_SOURCE_DISABLED);
        }
        var rows = repository.get().find(dataset, symbol, range);
        var today = LocalDate.now(clock.withZone(DailyBar.SEOUL));
        var bars = interval.aggregate(rows, range, today).stream()
                .map(ChartResponse.Bar::from)
                .toList();
        return new ChartResponse(
                1,
                dataset,
                symbol,
                interval,
                range.start(),
                range.end(),
                "KRW",
                false,
                DailyBar.SOURCE,
                "unknown",
                bars);
    }
}
