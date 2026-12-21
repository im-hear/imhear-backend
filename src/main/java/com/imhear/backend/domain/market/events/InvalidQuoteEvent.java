package com.imhear.backend.domain.market.events;

/** Only safe, bounded reason codes cross the validation boundary. */
public final class InvalidQuoteEvent extends RuntimeException {
    private final String reason;

    public InvalidQuoteEvent(String reason) {
        super(reason);
        this.reason = reason;
    }

    public String reason() {
        return reason;
    }
}
