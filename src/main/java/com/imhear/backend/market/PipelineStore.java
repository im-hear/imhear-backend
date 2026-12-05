package com.imhear.backend.market;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Reads the DATA-owned v1 payloads; never creates prices or modifies their tables. */
public interface PipelineStore {
    Optional<String> cachedQuote(String dataset, String symbol);
    Optional<String> persistedQuote(String dataset, String symbol);
    List<String> minuteBars(String dataset, String symbol, Instant start, Instant end);
}
