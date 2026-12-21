package com.imhear.backend.domain.market.service;

import com.imhear.backend.domain.market.config.MarketSettings;
import com.imhear.backend.domain.market.repository.PipelineStore;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import tools.jackson.databind.json.JsonMapper;

/** Opt-in, single-threaded service timings. Excludes HTTP and external I/O; not an SLA. */
@EnabledIfSystemProperty(named = "market.benchmark", matches = "true")
class MarketPerformanceTests {
    @Test
    void measureExistingKisReads() {
        var start = Instant.parse("2026-12-07T00:00:00Z");
        String quote =
                """
          {"schemaVersion":1,"dataset":"live-paper","market":"KRX","symbol":"005930","price":"70000",
          "volume":3,"cumulativeVolume":103,"eventTime":"2026-12-07T00:00:00Z","receivedAt":"2026-12-07T00:00:01Z",
          "eventId":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"}
          """;
        List<String> bars = java.util.stream.IntStream.range(0, 1440)
                .mapToObj(i ->
                        """
          {"start":"%s","intervalSeconds":60,"open":"70000","high":"70000","low":"70000","close":"70000",
          "volume":3,"version":1,"source":"kis-ticks","status":"provisional","coverage":"unknown"}
          """
                                .formatted(start.plusSeconds(i * 60L)))
                .toList();
        PipelineStore store = new PipelineStore() {
            public Optional<String> cachedQuote(String d, String s) {
                return Optional.of(quote);
            }

            public Optional<String> persistedQuote(String d, String s) {
                return Optional.of(quote);
            }

            public List<String> minuteBars(String d, String s, Instant a, Instant b) {
                return bars;
            }
        };
        var service = new MarketService(
                store,
                new MarketSettings("live-paper", 30, false),
                Clock.fixed(start.plusSeconds(10), ZoneOffset.UTC),
                JsonMapper.builder().build(),
                new SimpleMeterRegistry());
        for (int round = 0; round < 3; round++) {
            measure("kis-quote", 2000, 10000, () -> service.quote("005930"));
            measure("kis-1440-bars", 30, 100, () -> service.bars("005930", start, start.plusSeconds(86400), 5));
        }
    }

    private static void measure(String label, int warmup, int count, Runnable action) {
        for (int i = 0; i < warmup; i++) {
            action.run();
        }
        long[] times = new long[count];
        for (int i = 0; i < count; i++) {
            long begin = System.nanoTime();
            action.run();
            times[i] = System.nanoTime() - begin;
        }
        Arrays.sort(times);
        System.out.printf(
                "BENCH %s n=%d p50=%.3fms p95=%.3fms%n",
                label, count, times[count / 2] / 1e6, times[(int) (count * .95)] / 1e6);
    }
}
