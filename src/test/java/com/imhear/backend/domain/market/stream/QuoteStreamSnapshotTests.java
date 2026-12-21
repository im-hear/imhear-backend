package com.imhear.backend.domain.market.stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.imhear.backend.domain.market.config.MarketSettings;
import com.imhear.backend.domain.market.repository.PipelineStore;
import com.imhear.backend.domain.market.service.MarketService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class QuoteStreamSnapshotTests {
    @Test
    void redisDelayCannotOverrideDatabaseSnapshotOrReconnect() throws Exception {
        String dataset = "replay-kiwoom-quote-example";
        String raw;
        try (var input = getClass().getResourceAsStream("/market/kiwoom-tick.json")) {
            raw = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
        var store = mock(PipelineStore.class);
        when(store.cachedQuote(dataset, "005930")).thenReturn(Optional.of(raw.replace("70000", "60000")));
        when(store.persistedQuote(dataset, "005930")).thenReturn(Optional.of(raw));
        var mapper = JsonMapper.builder().build();
        var market = new MarketService(
                store, new MarketSettings(dataset, 30, true), Clock.systemUTC(), mapper, new SimpleMeterRegistry());
        var hub = new QuoteStreamHub(2, 4);
        try (var service = new QuoteStreamService(
                hub,
                mock(QuoteOutboxDispatcher.class),
                market,
                new QuoteStreamSettings(2, 4, 100, 1000, 100, "single-gateway"),
                mapper,
                new SimpleMeterRegistry())) {
            try (var first = service.open("005930")) {
                assertEquals(
                        "70000", first.next(1, TimeUnit.MILLISECONDS).data().price());
            }
            try (var again = service.open("005930")) {
                assertEquals(
                        "202612070000010000000000000000000103",
                        again.next(1, TimeUnit.MILLISECONDS).data().orderKey());
            }
            verify(store, never()).cachedQuote(anyString(), anyString());
            when(store.persistedQuote(dataset, "005930"))
                    .thenThrow(new IllegalStateException("private database detail"));
            assertThrows(RuntimeException.class, () -> service.open("005930"));
            assertEquals(0, hub.subscriberCount());
        }
    }
}
