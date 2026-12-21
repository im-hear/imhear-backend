package com.imhear.backend.domain.market.stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.imhear.backend.domain.market.dto.MarketData;
import com.imhear.backend.domain.market.events.QuoteEventStore;
import com.imhear.backend.domain.market.service.MarketService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "market.quote-stream.enabled=true", "market.pipeline.dataset=live-kiwoom-paper",
            "market.quote-stream.heartbeat-millis=100", "market.quote-stream.max-connections=2",
            "market.quote-stream.lifetime-millis=2000", "market.quote-stream.write-timeout-millis=500"
        })
class QuoteStreamHttpTests {
    @LocalServerPort
    int port;

    @Autowired
    QuoteStreamHub hub;

    @MockitoBean
    MarketService market;

    @MockitoBean
    QuoteEventStore store;

    @MockitoBean
    QuoteOutboxDispatcher dispatcher;

    @MockitoSpyBean
    QuoteStreamService service;

    @Autowired
    org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor quoteStreamExecutor;

    HttpClient client;

    @BeforeEach
    void setup() {
        client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
        when(market.snapshot("005930")).thenReturn(snapshot());
    }

    @AfterEach
    void cleanup() {
        hub.failAll("STREAM_UNAVAILABLE");
        client.close();
    }

    static MarketData.Quote snapshot() {
        var q = QuoteStreamHubTests.quote("005930", 1);
        return new MarketData.Quote(
                1,
                q.dataset(),
                q.symbol(),
                q.price(),
                q.currency(),
                q.asOf(),
                q.receivedAt(),
                q.sourceEventId(),
                q.source(),
                q.status(),
                q.coverage(),
                q.sample(),
                30,
                "test",
                null,
                q.asOf(),
                q.sourceEventId(),
                q.orderKey());
    }

    HttpRequest request(String symbol) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/quotes/" + symbol + "/stream"))
                .timeout(Duration.ofSeconds(5))
                .GET()
                .build();
    }

    static String frame(BufferedReader reader) throws Exception {
        var text = new StringBuilder();
        String line;
        while ((line = reader.readLine()) != null && !line.isEmpty())
            text.append(line).append('\n');
        return text.toString();
    }

    static String event(BufferedReader reader, String name) throws Exception {
        for (int i = 0; i < 40; i++) {
            String frame = frame(reader);
            if (frame.contains("event: " + name)) return frame;
            if (frame.isEmpty()) fail("Stream ended before " + name);
        }
        throw new AssertionError("Missing event " + name);
    }

    @Test
    void realHttpSnapshotUpdatesHeartbeatAndUnsubscribe() throws Exception {
        long started = System.nanoTime();
        var response = client.send(request("005930"), HttpResponse.BodyHandlers.ofInputStream());
        assertTrue(
                System.nanoTime() - started < TimeUnit.SECONDS.toNanos(2),
                "snapshot must arrive before stream lifetime ends");
        assertEquals(1, hub.subscriberCount());
        assertEquals(200, response.statusCode());
        assertTrue(response.headers().firstValue("Content-Type").orElseThrow().contains("text/event-stream"));
        assertEquals("no-store", response.headers().firstValue("Cache-Control").orElseThrow());
        try (var reader = new BufferedReader(new InputStreamReader(response.body()))) {
            assertTrue(frame(reader).contains("event: snapshot"));
            hub.publish(QuoteStreamHubTests.quote("005930", 2));
            String update = event(reader, "quote.updated");
            assertTrue(update.contains("event: quote.updated"), update);
            assertTrue(update.contains("sourceEventId"));
            assertTrue(frame(reader).contains(": heartbeat"));
            hub.failAll("STREAM_UNAVAILABLE");
            String error = event(reader, "stream.error");
            assertTrue(error.contains("event: stream.error"), error);
            assertTrue(error.contains("STREAM_UNAVAILABLE"));
        }
        assertEquals(0, hub.subscriberCount());
    }

    @Test
    void buffersEventArrivingDuringDbSnapshot() throws Exception {
        when(market.snapshot("005930")).thenAnswer(call -> {
            hub.publish(QuoteStreamHubTests.quote("005930", 3));
            return snapshot();
        });
        var response = client.send(request("005930"), HttpResponse.BodyHandlers.ofInputStream());
        try (var reader = new BufferedReader(new InputStreamReader(response.body()))) {
            assertTrue(frame(reader).contains("event: snapshot"));
            assertTrue(frame(reader).contains("event: quote.updated"));
        }
    }

    @Test
    void rejectsInvalidSymbolAndUnorderedSnapshotBeforeStartingStream() throws Exception {
        var invalid = client.send(request("bad"), HttpResponse.BodyHandlers.ofString());
        assertEquals(400, invalid.statusCode());
        assertTrue(invalid.headers().firstValue("Content-Type").orElseThrow().contains("application/problem+json"));
        assertTrue(invalid.body().contains("INVALID_MARKET_QUERY"));
        when(market.snapshot("005930"))
                .thenReturn(new MarketData.Quote(
                        1,
                        "live-kiwoom-paper",
                        "005930",
                        "70000",
                        "KRW",
                        null,
                        Instant.now(),
                        "a".repeat(64),
                        "kiwoom-rest-price",
                        "unverified",
                        "unknown",
                        false,
                        30,
                        "test",
                        null,
                        null,
                        null,
                        null));
        var unordered = client.send(request("005930"), HttpResponse.BodyHandlers.ofString());
        assertEquals(503, unordered.statusCode());
        assertTrue(unordered.body().contains("STREAM_SNAPSHOT_UNORDERED"));
        assertEquals(0, hub.subscriberCount());
    }

    @Test
    void reconnectIgnoresLastEventIdAndStartsWithDatabaseSnapshot() throws Exception {
        var req = HttpRequest.newBuilder(request("005930").uri())
                .header("Last-Event-ID", "9".repeat(36))
                .GET()
                .build();
        var response = client.send(req, HttpResponse.BodyHandlers.ofInputStream());
        try (var reader = new BufferedReader(new InputStreamReader(response.body()))) {
            String first = frame(reader);
            assertTrue(first.contains("event: snapshot"));
            assertTrue(first.contains("id: " + snapshot().orderKey()));
        }
    }

    @Test
    void missingSnapshotAndUnavailableDispatcherReturnSafeProblemDetails() throws Exception {
        var emptyStore = mock(com.imhear.backend.domain.market.repository.PipelineStore.class);
        when(emptyStore.persistedQuote(anyString(), anyString())).thenReturn(java.util.Optional.empty());
        var realMarket = new MarketService(
                emptyStore,
                new com.imhear.backend.domain.market.config.MarketSettings("live-kiwoom-paper", 30, false),
                java.time.Clock.systemUTC(),
                tools.jackson.databind.json.JsonMapper.builder().build(),
                new SimpleMeterRegistry());
        when(market.snapshot("005930")).thenAnswer(call -> realMarket.snapshot("005930"));
        var missing = client.send(request("005930"), HttpResponse.BodyHandlers.ofString());
        assertEquals(404, missing.statusCode());
        assertTrue(missing.body().contains("QUOTE_NOT_FOUND"));
        doThrow(new StreamFailure("STREAM_UNAVAILABLE", new IllegalStateException("private-password")))
                .when(dispatcher)
                .requireAvailable();
        var unavailable = client.send(request("005930"), HttpResponse.BodyHandlers.ofString());
        assertEquals(503, unavailable.statusCode());
        assertTrue(unavailable.body().contains("STREAM_UNAVAILABLE"));
        assertFalse(unavailable.body().contains("private-password"));
        assertEquals(0, hub.subscriberCount());
    }

    @Test
    void closureBeforeWriterStartsReturnsFailureInsteadOfEmptySuccess() throws Exception {
        doAnswer(call -> {
                    var session = (QuoteStreamHub.Session) call.callRealMethod();
                    session.fail("STREAM_OVERFLOW");
                    return session;
                })
                .when(service)
                .open("005930");
        var response = client.send(request("005930"), HttpResponse.BodyHandlers.ofString());
        assertEquals(503, response.statusCode());
        assertTrue(response.body().contains("STREAM_OVERFLOW"));
        assertEquals(0, hub.admittedCount());
    }

    @Test
    void executorRejectionReturnsCapacityAndReleasesNewSubscription() throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (quoteStreamExecutor.getActiveCount() > 0 && System.nanoTime() < deadline) Thread.sleep(10);
        var entered = new java.util.concurrent.CountDownLatch(2);
        var release = new java.util.concurrent.CountDownLatch(1);
        try {
            for (int i = 0; i < 2; i++)
                quoteStreamExecutor.execute(() -> {
                    entered.countDown();
                    try {
                        release.await(10, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                });
            assertTrue(entered.await(2, TimeUnit.SECONDS));
            var response = client.send(request("005930"), HttpResponse.BodyHandlers.ofString());
            assertEquals(429, response.statusCode());
            assertTrue(response.body().contains("STREAM_CAPACITY"));
            assertEquals(0, hub.subscriberCount());
            assertEquals(0, hub.admittedCount());
        } finally {
            release.countDown();
        }
    }

    @Test
    void capacityIsLimitedAndRestoredAfterClose() throws Exception {
        var a = hub.subscribe("005930");
        var b = hub.subscribe("005930");
        var response = client.send(request("005930"), HttpResponse.BodyHandlers.ofString());
        assertEquals(429, response.statusCode());
        a.close();
        b.close();
        assertEquals(0, hub.admittedCount());
    }
}
