package com.imhear.backend.domain.market.stream;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class QuoteStreamHubTests {
    static StreamQuote quote(String symbol, int order) {
        return new StreamQuote(
                1,
                "live-kiwoom-paper",
                symbol,
                "70000",
                "KRW",
                Instant.parse("2026-12-07T00:00:01Z"),
                Instant.parse("2026-12-07T00:00:02Z"),
                String.format("%064d", order),
                String.format("%036d", order),
                "kiwoom-ticks",
                "stale",
                false,
                30,
                "unknown");
    }

    @Test
    void buffersDuringSnapshotAndNeverRegresses() throws Exception {
        var hub = new QuoteStreamHub(10, 5);
        var session = hub.subscribe("005930");
        hub.publish(quote("005930", 2));
        hub.publish(quote("005930", 4));
        hub.publish(quote("000660", 5));
        session.initialize(quote("005930", 3));
        assertEquals("snapshot", session.next(1, TimeUnit.MILLISECONDS).name());
        assertEquals(quote("005930", 4), session.next(1, TimeUnit.MILLISECONDS).data());
        hub.publish(quote("005930", 3));
        hub.publish(quote("005930", 4));
        assertNull(session.next(1, TimeUnit.MILLISECONDS));
        hub.publish(quote("005930", 5));
        assertEquals(quote("005930", 5), session.next(1, TimeUnit.MILLISECONDS).data());
    }

    @Test
    void overflowDisconnectsOnlySlowSubscriber() throws Exception {
        var hub = new QuoteStreamHub(3, 2);
        var slow = hub.subscribe("005930");
        var fast = hub.subscribe("005930");
        slow.initialize(quote("005930", 1));
        fast.initialize(quote("005930", 1));
        fast.next(1, TimeUnit.MILLISECONDS);
        hub.publish(quote("005930", 2));
        fast.next(1, TimeUnit.MILLISECONDS);
        hub.publish(quote("005930", 3));
        assertEquals("STREAM_OVERFLOW", slow.failure());
        assertEquals(1, hub.subscriberCount());
        assertEquals(quote("005930", 3), fast.next(1, TimeUnit.MILLISECONDS).data());
    }

    @Test
    void closeAndFailedInitializationReleaseSubscriptionAndCapacity() {
        var hub = new QuoteStreamHub(1, 2);
        var first = hub.subscribe("005930");
        assertThrows(StreamFailure.class, () -> hub.subscribe("005930"));
        first.close();
        first.close();
        assertEquals(0, hub.subscriberCount());
        var next = hub.subscribe("005930");
        assertThrows(StreamFailure.class, () -> next.initialize(quote("000660", 1)));
        next.close();
        assertEquals(0, hub.subscriberCount());
    }

    @Test
    void reconnectStartsFromNewSnapshotAndIgnoresOldBacklog() throws Exception {
        var hub = new QuoteStreamHub(3, 5);
        var first = hub.subscribe("005930");
        first.initialize(quote("005930", 3));
        first.close();
        var again = hub.subscribe("005930");
        hub.publish(quote("005930", 4));
        again.initialize(quote("005930", 5));
        assertEquals(quote("005930", 5), again.next(1, TimeUnit.MILLISECONDS).data());
        assertNull(again.next(1, TimeUnit.MILLISECONDS));
    }

    @Test
    void sameOrderDifferentSourceFailsClosed() {
        var hub = new QuoteStreamHub(2, 4);
        var s = hub.subscribe("005930");
        s.initialize(quote("005930", 2));
        var q = quote("005930", 2);
        hub.publish(new StreamQuote(
                q.schemaVersion(),
                q.dataset(),
                q.symbol(),
                "80000",
                q.currency(),
                q.asOf(),
                q.receivedAt(),
                "a".repeat(64),
                q.orderKey(),
                q.source(),
                q.status(),
                q.sample(),
                q.maxAgeSeconds(),
                q.coverage()));
        assertEquals("STREAM_ORDER_CONFLICT", s.failure());
    }
}
