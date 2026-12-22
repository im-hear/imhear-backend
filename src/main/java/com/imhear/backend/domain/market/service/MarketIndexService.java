package com.imhear.backend.domain.market.service;

import com.imhear.backend.domain.market.dto.MarketIndices;
import com.imhear.backend.domain.market.exception.MarketFailure;
import com.imhear.backend.domain.market.repository.NaverIndexReader;
import java.time.Clock;
import java.time.Instant;
import org.springframework.stereotype.Service;

@Service
public class MarketIndexService {
    private final NaverIndexReader reader;
    private final Clock clock;
    private MarketIndices cached;
    private Instant refreshAt = Instant.MIN;

    public MarketIndexService(NaverIndexReader reader, Clock clock) {
        this.reader = reader;
        this.clock = clock;
    }

    public synchronized MarketIndices current() {
        if (!clock.instant().isBefore(refreshAt)) {
            try {
                cached = reader.read(clock.instant());
                refreshAt = clock.instant().plusSeconds(30);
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
