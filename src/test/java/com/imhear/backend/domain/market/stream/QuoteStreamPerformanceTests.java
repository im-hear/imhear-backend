package com.imhear.backend.domain.market.stream;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

@EnabledIfSystemProperty(named = "market.benchmark", matches = "true")
class QuoteStreamPerformanceTests {
    @Test
    void measuresBoundedFanoutWithOneSlowSubscriber() throws Exception {
        for (int run = 1; run <= 3; run++) {
            var hub = new QuoteStreamHub(101, 128);
            var slow = hub.subscribe("005930");
            slow.initialize(QuoteStreamHubTests.quote("005930", 1));
            var sessions = new ArrayList<QuoteStreamHub.Session>();
            for (int n = 0; n < 100; n++) {
                var s = hub.subscribe("005930");
                s.initialize(QuoteStreamHubTests.quote("005930", 1));
                s.next(1, TimeUnit.MILLISECONDS);
                sessions.add(s);
            }
            long[] samples = new long[1000];
            int peak = 0;
            for (int n = 0; n < 1200; n++) {
                var q = QuoteStreamHubTests.quote("005930", n + 2);
                long begin = System.nanoTime();
                hub.publish(q);
                long elapsed = System.nanoTime() - begin;
                if (n >= 200) samples[n - 200] = elapsed;
                for (var s : sessions) {
                    peak = Math.max(peak, s.queued());
                    assertEquals(
                            q.orderKey(),
                            s.next(1, TimeUnit.MILLISECONDS).data().orderKey());
                }
            }
            assertEquals("STREAM_OVERFLOW", slow.failure());
            assertEquals(100, hub.subscriberCount());
            Arrays.sort(samples);
            System.out.printf(
                    "SSE_FANOUT run=%d subscribers=100 samples=1000 p50=%.3fms p95=%.3fms peakQueue=%d errors=0 slowDisconnected=1%n",
                    run, samples[499] / 1e6, samples[949] / 1e6, peak);
            sessions.forEach(QuoteStreamHub.Session::close);
            assertEquals(0, hub.admittedCount());
        }
    }
}
