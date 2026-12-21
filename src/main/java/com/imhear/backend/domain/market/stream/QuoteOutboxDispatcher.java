package com.imhear.backend.domain.market.stream;

import com.imhear.backend.domain.market.config.MarketSettings;
import com.imhear.backend.domain.market.events.EventRecord;
import com.imhear.backend.domain.market.events.QuoteEventDecoder;
import com.imhear.backend.domain.market.events.QuoteEventStore;
import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public final class QuoteOutboxDispatcher implements AutoCloseable {
    private final QuoteEventStore store;
    private final QuoteEventStore.DispatcherLock lock;
    private final QuoteStreamHub hub;
    private final MarketSettings market;
    private final Clock clock;
    private final MeterRegistry metrics;
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon().name("quote-outbox-dispatcher").factory());
    private volatile boolean available;
    private boolean closed;

    public QuoteOutboxDispatcher(
            QuoteEventStore store, QuoteStreamHub hub, MarketSettings market, Clock clock, MeterRegistry metrics) {
        this.store = store;
        this.hub = hub;
        this.market = market;
        this.clock = clock;
        this.metrics = metrics;
        lock = store.acquireDispatcherLock();
        metrics.gauge("market.quote.stream.connections", hub, QuoteStreamHub::subscriberCount);
        metrics.gauge("market.quote.stream.admitted", hub, QuoteStreamHub::admittedCount);
        metrics.gauge("market.quote.stream.available", this, d -> d.available ? 1 : 0);
    }

    public void start() {
        scheduler.scheduleWithFixedDelay(this::poll, 0, 200, TimeUnit.MILLISECONDS);
    }

    public boolean available() {
        return available;
    }

    public void requireAvailable() {
        if (!available) throw new StreamFailure("STREAM_UNAVAILABLE");
    }

    public synchronized void poll() {
        if (closed) return;
        var timer = io.micrometer.core.instrument.Timer.start(metrics);
        try {
            lock.verify();
            var decoder = new QuoteEventDecoder(market.dataset());
            for (var row : store.pendingChanges(100)) {
                var event = decoder.decode(new EventRecord(
                        "imhear." + row.dataset() + ".derived.v1",
                        0,
                        row.id(),
                        row.symbol().getBytes(StandardCharsets.UTF_8),
                        row.payload().getBytes(StandardCharsets.UTF_8)));
                if (event.quote() == null) throw new StreamFailure("STREAM_INVALID_OUTBOX");
                hub.publish(StreamQuote.event(event.quote(), market.maxAgeSeconds(), clock));
                lock.acknowledgeDelivery(row.id());
                metrics.counter("market.quote.stream.dispatched").increment();
            }
            available = true;
        } catch (RuntimeException failure) {
            available = false;
            hub.failAll("STREAM_UNAVAILABLE");
            metrics.counter("market.quote.stream.dispatch.failures").increment();
        } finally {
            timer.stop(metrics.timer("market.quote.stream.dispatch.duration"));
        }
    }

    @Override
    public synchronized void close() {
        closed = true;
        available = false;
        scheduler.shutdownNow();
        hub.failAll("STREAM_UNAVAILABLE");
        lock.close();
    }
}
