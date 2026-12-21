package com.imhear.backend.domain.market.events;

public enum ProcessingResult {
    APPLIED,
    DUPLICATE,
    STALE,
    QUARANTINED,
    DEFERRED_BAR,
    DEFERRED_ALERT
}
