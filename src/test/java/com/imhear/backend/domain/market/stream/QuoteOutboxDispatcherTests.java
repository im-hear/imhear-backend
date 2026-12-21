package com.imhear.backend.domain.market.stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.imhear.backend.domain.market.config.MarketSettings;
import com.imhear.backend.domain.market.events.QuoteEventStore;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class QuoteOutboxDispatcherTests {
    @Test
    void publishesCommittedRowsBeforeAcknowledgementAndRetriesWithoutDuplicate() throws Exception {
        var store = mock(QuoteEventStore.class);
        var lock = mock(QuoteEventStore.DispatcherLock.class);
        when(store.acquireDispatcherLock()).thenReturn(lock);
        var raw = new String(
                getClass().getResourceAsStream("/market/quote-updated.json").readAllBytes(), StandardCharsets.UTF_8);
        when(store.pendingChanges(100))
                .thenReturn(List.of(
                        new QuoteEventStore.PendingChange(3, "unused", "replay-kiwoom-quote-example", "005930", raw)));
        var hub = new QuoteStreamHub(3, 8);
        var s = hub.subscribe("005930");
        var q = QuoteStreamHubTests.quote("005930", 1);
        var snapshot = new StreamQuote(
                1,
                "replay-kiwoom-quote-example",
                q.symbol(),
                q.price(),
                q.currency(),
                q.asOf(),
                q.receivedAt(),
                q.sourceEventId(),
                q.orderKey(),
                q.source(),
                "sample",
                true,
                30,
                "unknown");
        s.initialize(snapshot);
        s.next(1, TimeUnit.MILLISECONDS);
        try (var dispatcher = new QuoteOutboxDispatcher(
                store,
                hub,
                new MarketSettings("replay-kiwoom-quote-example", 30, true),
                Clock.systemUTC(),
                new SimpleMeterRegistry())) {
            doAnswer(call -> {
                        assertEquals(1, s.queued());
                        return null;
                    })
                    .when(lock)
                    .acknowledgeDelivery(3);
            dispatcher.poll();
            assertEquals("70000", s.next(1, TimeUnit.MILLISECONDS).data().price());
            doNothing().when(lock).acknowledgeDelivery(3);
            dispatcher.poll();
            assertNull(s.next(1, TimeUnit.MILLISECONDS));
            assertTrue(dispatcher.available());
            verify(lock, times(2)).acknowledgeDelivery(3);
            when(store.pendingChanges(100)).thenThrow(new IllegalStateException("private db details"));
            dispatcher.poll();
            assertFalse(dispatcher.available());
            assertEquals("STREAM_UNAVAILABLE", s.failure());
            assertEquals(0, hub.subscriberCount());
        }
        verify(lock).close();
    }
}
