package com.imhear.backend.market.events;

public enum ProcessingResult {
    APPLIED,
    DUPLICATE,
    STALE,
    QUARANTINED,
    DEFERRED_BAR,
    DEFERRED_ALERT
}
