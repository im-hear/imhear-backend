package com.imhear.backend.domain.market.stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.imhear.backend.domain.market.service.MarketService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.OutputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class QuoteStreamServiceTests {
    @Test
    void blockedSocketIsUnsubscribedButCapacityHeldUntilWriterExits() throws Exception {
        var hub = new QuoteStreamHub(1, 4);
        var market = mock(MarketService.class);
        doReturn(QuoteStreamHttpTests.snapshot()).when(market).snapshot("005930");
        var dispatcher = mock(QuoteOutboxDispatcher.class);
        var settings = new QuoteStreamSettings(1, 4, 100, 1000, 100, "single-gateway");
        var blocked = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var service = new QuoteStreamService(
                        hub, dispatcher, market, settings, JsonMapper.builder().build(), new SimpleMeterRegistry());
                var executor = Executors.newSingleThreadExecutor()) {
            var session = service.open("005930");
            var writer = executor.submit(() -> {
                service.write(session, new OutputStream() {
                    @Override
                    public void write(int value) {
                        blocked.countDown();
                        try {
                            release.await(3, TimeUnit.SECONDS);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                    }
                });
                return null;
            });
            try {
                assertTrue(blocked.await(2, TimeUnit.SECONDS));
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
                while (!session.closed() && System.nanoTime() < deadline) Thread.sleep(10);
                assertEquals("STREAM_SLOW_CLIENT", session.failure());
                assertEquals(0, hub.subscriberCount());
                assertEquals(1, hub.admittedCount());
                assertThrows(StreamFailure.class, () -> service.open("005930"));
            } finally {
                release.countDown();
            }
            writer.get(3, TimeUnit.SECONDS);
            assertEquals(0, hub.admittedCount());
        }
    }

    @Test
    void snapshotFailureAndDispatcherFailureNeverLeakSubscriptions() {
        var hub = new QuoteStreamHub(2, 4);
        var market = mock(MarketService.class);
        var dispatcher = mock(QuoteOutboxDispatcher.class);
        try (var service = new QuoteStreamService(
                hub,
                dispatcher,
                market,
                new QuoteStreamSettings(2, 4, 100, 1000, 100, "single-gateway"),
                JsonMapper.builder().build(),
                new SimpleMeterRegistry())) {
            when(market.snapshot("005930")).thenThrow(new IllegalStateException("private"));
            assertThrows(IllegalStateException.class, () -> service.open("005930"));
            assertEquals(0, hub.subscriberCount());
            assertEquals(0, hub.admittedCount());
            doReturn(QuoteStreamHttpTests.snapshot()).when(market).snapshot("005930");
            doNothing()
                    .doThrow(new StreamFailure("STREAM_UNAVAILABLE"))
                    .when(dispatcher)
                    .requireAvailable();
            assertThrows(StreamFailure.class, () -> service.open("005930"));
            assertEquals(0, hub.admittedCount());
        }
    }
}
