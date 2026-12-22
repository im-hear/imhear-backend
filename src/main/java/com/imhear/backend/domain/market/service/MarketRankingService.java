package com.imhear.backend.domain.market.service;

import com.imhear.backend.domain.market.dto.MarketRanking;
import com.imhear.backend.domain.market.exception.MarketFailure;
import com.imhear.backend.domain.market.repository.NaverRankingReader;
import java.time.Clock;
import java.time.Instant;
import org.springframework.stereotype.Service;

@Service
public class MarketRankingService {
    private final NaverRankingReader reader;
    private final Clock clock;
    private MarketRanking cached;
    private Instant refreshAt = Instant.MIN;

    public MarketRankingService(NaverRankingReader reader, Clock clock) {
        this.reader = reader;
        this.clock = clock;
    }

    public synchronized MarketRanking current() {
        if (!clock.instant().isBefore(refreshAt)) {
            try {
                cached = reader.read(clock.instant());
                refreshAt = clock.instant().plusSeconds(5);
            } catch (MarketFailure error) {
                cached = null;
                refreshAt = clock.instant().plusSeconds(5);
                throw error;
            }
        }
        if (cached == null) throw MarketFailure.unavailable();
        return cached;
    }
}
