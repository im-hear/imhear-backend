package com.imhear.backend.domain.market.repository;

import com.imhear.backend.domain.market.domain.PreviousClose;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** DATA의 v1 payload를 읽으며 원천 시세와 스키마는 수정하지 않는다. */
public interface PipelineStore {
    Optional<String> cachedQuote(String dataset, String symbol);

    Optional<String> persistedQuote(String dataset, String symbol);

    default Optional<PreviousClose> previousClose(String dataset, String symbol, LocalDate businessDate) {
        return Optional.empty();
    }

    List<String> minuteBars(String dataset, String symbol, Instant start, Instant end);
}
