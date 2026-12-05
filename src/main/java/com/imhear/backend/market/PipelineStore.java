package com.imhear.backend.market;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** DATA의 v1 payload를 읽으며 원천 시세와 스키마는 수정하지 않는다. */
public interface PipelineStore {
    Optional<String> cachedQuote(String dataset, String symbol);

    Optional<String> persistedQuote(String dataset, String symbol);

    List<String> minuteBars(String dataset, String symbol, Instant start, Instant end);
}
