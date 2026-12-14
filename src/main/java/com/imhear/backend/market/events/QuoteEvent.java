package com.imhear.backend.market.events;

import java.time.Instant;

public record QuoteEvent(
        String eventId,
        String dataset,
        String symbol,
        String sourceEventId,
        String price,
        Instant asOf,
        Instant receivedAt,
        String orderKey,
        boolean sample) {}
