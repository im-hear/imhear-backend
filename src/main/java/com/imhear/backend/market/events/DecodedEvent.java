package com.imhear.backend.market.events;

public record DecodedEvent(Kind kind, QuoteEvent quote, String canonical, String fingerprint) {
    public enum Kind {
        QUOTE,
        BAR,
        ALERT
    }
}
