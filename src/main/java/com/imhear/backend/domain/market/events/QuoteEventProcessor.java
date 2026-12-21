package com.imhear.backend.domain.market.events;

/** Returning means state or quarantine is durable; the Kafka adapter may then commit its offset. */
public final class QuoteEventProcessor {
    private final QuoteEventDecoder decoder;
    private final QuoteEventStore store;

    public QuoteEventProcessor(QuoteEventDecoder decoder, QuoteEventStore store) {
        this.decoder = decoder;
        this.store = store;
    }

    public ProcessingResult process(EventRecord record) {
        DecodedEvent event;
        try {
            event = decoder.decode(record);
        } catch (InvalidQuoteEvent invalid) {
            store.quarantine(record, invalid.reason());
            return ProcessingResult.QUARANTINED;
        }
        if (event.kind() != DecodedEvent.Kind.QUOTE) {
            ProcessingResult result = event.kind() == DecodedEvent.Kind.BAR
                    ? ProcessingResult.DEFERRED_BAR
                    : ProcessingResult.DEFERRED_ALERT;
            store.quarantine(record, result.name());
            return result;
        }
        return store.apply(record, event);
    }
}
