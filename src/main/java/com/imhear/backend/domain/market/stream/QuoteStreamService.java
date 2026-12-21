package com.imhear.backend.domain.market.stream;

import com.imhear.backend.domain.market.service.MarketService;
import io.micrometer.core.instrument.MeterRegistry;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import tools.jackson.databind.json.JsonMapper;

public final class QuoteStreamService implements AutoCloseable {
    private final QuoteStreamHub hub;
    private final QuoteOutboxDispatcher dispatcher;
    private final MarketService market;
    private final QuoteStreamSettings settings;
    private final JsonMapper json;
    private final MeterRegistry metrics;
    private final ScheduledExecutorService watchdog = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon().name("quote-stream-watchdog").factory());

    public QuoteStreamService(
            QuoteStreamHub hub,
            QuoteOutboxDispatcher dispatcher,
            MarketService market,
            QuoteStreamSettings settings,
            JsonMapper json,
            MeterRegistry metrics) {
        this.hub = hub;
        this.dispatcher = dispatcher;
        this.market = market;
        this.settings = settings;
        this.json = json;
        this.metrics = metrics;
        watchdog.scheduleWithFixedDelay(
                () -> hub.expireWrites(TimeUnit.MILLISECONDS.toNanos(settings.writeTimeoutMillis())),
                100,
                100,
                TimeUnit.MILLISECONDS);
    }

    public QuoteStreamHub.Session open(String symbol) {
        dispatcher.requireAvailable();
        var session = hub.subscribe(symbol);
        try {
            session.initialize(StreamQuote.snapshot(market.snapshot(symbol)));
            dispatcher.requireAvailable();
            return session;
        } catch (RuntimeException failure) {
            session.close();
            throw failure;
        }
    }

    public void write(QuoteStreamHub.Session session, OutputStream output) throws IOException {
        if (!session.startWriting())
            throw new StreamFailure(session.failure() == null ? "STREAM_CLOSED" : session.failure());
        boolean sentFrame = false;
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(settings.lifetimeMillis());
        try {
            while (!session.closed()) {
                if (System.nanoTime() >= deadline) {
                    session.fail("STREAM_RECONNECT");
                    break;
                }
                var frame = session.next(settings.heartbeatMillis(), TimeUnit.MILLISECONDS);
                if (session.closed()) break;
                session.beginWrite();
                try {
                    if (frame == null) output.write(": heartbeat\n\n".getBytes(StandardCharsets.UTF_8));
                    else {
                        output.write(("id: " + frame.data().orderKey() + "\nevent: " + frame.name() + "\ndata: ")
                                .getBytes(StandardCharsets.UTF_8));
                        output.write(json.writeValueAsBytes(frame.data()));
                        output.write("\n\n".getBytes(StandardCharsets.UTF_8));
                    }
                    output.flush();
                    sentFrame = true;
                } finally {
                    session.endWrite();
                }
            }
            if (!sentFrame && session.failure() != null) throw new StreamFailure(session.failure());
            if (session.failure() != null && !session.failure().equals("STREAM_SLOW_CLIENT")) {
                session.beginWrite();
                try {
                    output.write("event: stream.error\ndata: ".getBytes(StandardCharsets.UTF_8));
                    output.write(json.writeValueAsBytes(Map.of(
                            "code",
                            session.failure(),
                            "retryable",
                            true,
                            "traceId",
                            UUID.randomUUID().toString(),
                            "message",
                            "최신 시세로 다시 연결해 주세요.")));
                    output.write("\n\n".getBytes(StandardCharsets.UTF_8));
                    output.flush();
                } finally {
                    session.endWrite();
                }
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } finally {
            metrics.counter(
                            "market.quote.stream.closed",
                            "reason",
                            session.failure() == null ? "DISCONNECTED" : session.failure())
                    .increment();
            session.finishWriting();
        }
    }

    @Override
    public void close() {
        watchdog.shutdownNow();
        hub.failAll("STREAM_UNAVAILABLE");
    }
}
