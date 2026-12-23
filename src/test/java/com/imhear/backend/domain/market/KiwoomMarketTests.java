package com.imhear.backend.domain.market;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.imhear.backend.domain.market.repository.PipelineStore;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(
        properties = {"market.pipeline.dataset=replay-kiwoom-quote-example", "market.pipeline.allow-replay=true"})
@AutoConfigureMockMvc
class KiwoomMarketTests {
    static final String DATASET = "replay-kiwoom-quote-example";

    @Autowired
    MockMvc mvc;

    @MockitoBean
    PipelineStore store;

    @MockitoBean
    Clock clock;

    static String fixture(String name) throws Exception {
        try (var input = KiwoomMarketTests.class.getResourceAsStream("/market/" + name + ".json")) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @BeforeEach
    void setup() {
        when(clock.instant()).thenReturn(Instant.parse("2026-12-07T00:00:30Z"));
    }

    @Test
    void tickPreservesDataIdentityAndFixedWidthOrdering() throws Exception {
        when(store.cachedQuote(DATASET, "005930")).thenReturn(Optional.of(fixture("kiwoom-tick")));
        mvc.perform(get("/api/v1/quotes/005930"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("source").value("kiwoom-ticks"))
                .andExpect(jsonPath("sourceEventId")
                        .value("40ae839bef109deb231c29f46e51991ebcd50384ac9128786a1b36d3334d7076"))
                .andExpect(
                        jsonPath("eventId").value("40ae839bef109deb231c29f46e51991ebcd50384ac9128786a1b36d3334d7076"))
                .andExpect(jsonPath("orderKey").value("202612070000010000000000000000000103"))
                .andExpect(jsonPath("status").value("sample"))
                .andExpect(header().string("Cache-Control", "no-store"));
    }

    @Test
    void snapshotUsesDatabaseEvenWhenRedisHasAnotherPrice() throws Exception {
        when(store.cachedQuote(DATASET, "005930"))
                .thenReturn(Optional.of(fixture("kiwoom-tick").replace("70000", "60000")));
        when(store.persistedQuote(DATASET, "005930")).thenReturn(Optional.of(fixture("kiwoom-tick")));
        mvc.perform(get("/api/v1/quotes/005930/snapshot"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("price").value("70000"))
                .andExpect(jsonPath("orderKey").value("202612070000010000000000000000000103"))
                .andExpect(header().string("Cache-Control", "no-store"));
        verify(store, never()).cachedQuote(anyString(), anyString());
    }

    @Test
    void snapshotFailsClosedWhenDatabaseIsUnavailable() throws Exception {
        when(store.cachedQuote(DATASET, "005930")).thenReturn(Optional.of(fixture("kiwoom-tick")));
        when(store.persistedQuote(DATASET, "005930")).thenThrow(new IllegalStateException("db offline"));
        mvc.perform(get("/api/v1/quotes/005930/snapshot"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("code").value("MARKET_UNAVAILABLE"));
    }

    @Test
    void snapshotDistinguishesMissingAndInvalidSymbol() throws Exception {
        mvc.perform(get("/api/v1/quotes/005930/snapshot")).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/quotes/invalid/snapshot")).andExpect(status().isBadRequest());
    }

    @Test
    void missingCumulativeVolumeCannotInventOrdering() throws Exception {
        when(store.persistedQuote(DATASET, "005930"))
                .thenReturn(Optional.of(
                        fixture("kiwoom-tick").replace("\"cumulativeVolume\": 103", "\"cumulativeVolume\": 0")));
        mvc.perform(get("/api/v1/quotes/005930")).andExpect(status().isServiceUnavailable());
    }

    @Test
    void emptyBarsStillIdentifyKiwoomDataset() throws Exception {
        mvc.perform(get("/api/v1/bars/005930")
                        .param("start", "2026-12-07T00:00:00Z")
                        .param("end", "2026-12-07T00:01:00Z"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("source").value("kiwoom-ticks"))
                .andExpect(jsonPath("bars").isEmpty());
    }

    @Test
    void kiwoomTickBarsAreAcceptedButKisBarsAreRejected() throws Exception {
        var start = Instant.parse("2026-12-07T00:00:00Z");
        var end = start.plusSeconds(60);
        String bar =
                """
            {"start":"2026-12-07T00:00:00Z","intervalSeconds":60,"open":"70000","high":"70000","low":"70000","close":"70000",
            "volume":3,"version":1,"source":"kiwoom-ticks","status":"provisional","coverage":"unknown"}
            """;
        when(store.minuteBars(DATASET, "005930", start, end)).thenReturn(List.of(bar));
        mvc.perform(get("/api/v1/bars/005930").param("start", start.toString()).param("end", end.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("bars[0].volume").value(3));
        when(store.minuteBars(DATASET, "005930", start, end))
                .thenReturn(List.of(bar.replace("kiwoom-ticks", "kis-ticks")));
        mvc.perform(get("/api/v1/bars/005930").param("start", start.toString()).param("end", end.toString()))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void microsecondsAndOffsetAreNormalizedWithoutLosingOrderingPrecision() throws Exception {
        String tick = fixture("kiwoom-tick").replace("2026-12-07T00:00:01Z", "2026-12-07T09:00:01.123456+09:00");
        when(store.persistedQuote(DATASET, "005930")).thenReturn(Optional.of(tick));
        mvc.perform(get("/api/v1/quotes/005930/snapshot"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("orderKey").value("202612070000011234560000000000000103"));
    }

    @Test
    void invalidCumulativeVolumeCannotProduceAnOrderingKey() throws Exception {
        String tick = fixture("kiwoom-tick");
        for (String invalid : List.of("null", "-1", "1.5", "1000000000000001", "\"103\"")) {
            when(store.persistedQuote(DATASET, "005930"))
                    .thenReturn(
                            Optional.of(tick.replace("\"cumulativeVolume\": 103", "\"cumulativeVolume\": " + invalid)));
            mvc.perform(get("/api/v1/quotes/005930/snapshot")).andExpect(status().isServiceUnavailable());
        }
    }

    @Test
    void snapshotDoesNotLeakDatabaseErrorDetails() throws Exception {
        when(store.persistedQuote(DATASET, "005930"))
                .thenThrow(new IllegalStateException("private-db-host: SELECT payload FROM processing_latest"));
        mvc.perform(get("/api/v1/quotes/005930/snapshot"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("code").value("MARKET_UNAVAILABLE"))
                .andExpect(content()
                        .string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("private-db-host"))));
    }

    @Test
    void combinesDisjointMinutesWithoutInventingMissingVolume() throws Exception {
        var start = Instant.parse("2026-12-07T00:00:00Z");
        var end = start.plusSeconds(600);
        String rest =
                """
            {"start":"2026-12-07T00:00:00Z","intervalSeconds":60,"open":"100","high":"105","low":"99","close":"104",
            "volume":0,"version":1,"source":"kiwoom-rest-minute","status":"provisional","coverage":"unknown"}
            """;
        String tick = rest.replace("kiwoom-rest-minute", "kiwoom-ticks")
                .replace("00:00:00Z", "00:01:00Z")
                .replace(":0,", ":4,")
                .replace("104", "102");
        when(store.minuteBars(DATASET, "005930", start, end))
                .thenReturn(List.of(rest, tick, tick.replace("00:01:00Z", "00:05:00Z")));
        mvc.perform(get("/api/v1/bars/005930")
                        .param("start", start.toString())
                        .param("end", end.toString())
                        .param("intervalMinutes", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("source").value("kiwoom-mixed"))
                .andExpect(jsonPath("bars[0].source").value("kiwoom-mixed"))
                .andExpect(jsonPath("bars[0].observedMinutes").value(2))
                .andExpect(jsonPath("bars[0].close").value("102"))
                .andExpect(jsonPath("bars[0].volume").value(4))
                .andExpect(jsonPath("bars[1].gapBefore").value("unknown"));
        when(store.minuteBars(DATASET, "005930", start, end)).thenReturn(List.of(rest, rest));
        mvc.perform(get("/api/v1/bars/005930").param("start", start.toString()).param("end", end.toString()))
                .andExpect(status().isServiceUnavailable());
    }
}
