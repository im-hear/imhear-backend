package com.imhear.backend.domain.market;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.imhear.backend.domain.market.domain.PreviousClose;
import com.imhear.backend.domain.market.repository.PipelineStore;
import io.micrometer.core.instrument.MeterRegistry;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class MarketQuoteContractTests {
    @Autowired
    MockMvc mvc;

    @Autowired
    MeterRegistry metrics;

    @MockitoBean
    PipelineStore store;

    @MockitoBean
    Clock clock;

    static String quote(String symbol, String time) {
        return """
            {"schemaVersion":1,"dataset":"live-paper","market":"KRX","symbol":"%s",
             "price":"123456","eventTime":"%s","receivedAt":"2026-12-03T00:00:02Z",
             "eventId":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"}
            """
                .formatted(symbol, time);
    }

    void now() {
        when(clock.instant()).thenReturn(Instant.parse("2026-12-03T00:00:30Z"));
    }

    @Test
    void sourceSnapshotIsPreservedAndSuccessfulResponsesCannotBeCached() throws Exception {
        now();
        when(store.cachedQuote("live-paper", "005930"))
                .thenReturn(Optional.of(quote("005930", "2026-12-03T00:00:00Z")));
        mvc.perform(get("/api/v1/quotes/005930"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("price").value("123456"))
                .andExpect(jsonPath("asOf").value("2026-12-03T00:00:00Z"))
                .andExpect(jsonPath("receivedAt").value("2026-12-03T00:00:02Z"))
                .andExpect(jsonPath("status").value("fresh"))
                .andExpect(jsonPath("previousCloseStatus").value("MISSING"))
                .andExpect(jsonPath("previousClose").hasJsonPath())
                .andExpect(jsonPath("previousClose").isEmpty())
                .andExpect(jsonPath("changeRate").isEmpty())
                .andExpect(jsonPath("direction").isEmpty());
        verify(store, never()).persistedQuote(anyString(), anyString());
    }

    @ParameterizedTest
    @ValueSource(strings = {"cache", "mysql", "snapshot"})
    void readsExplicitFridayCloseForMondayExactlyOnce(String path) throws Exception {
        var day = LocalDate.parse("2026-12-21");
        var data = quote("005930", "2026-12-21T00:00:00Z")
                .replace("123456", "75000")
                .replace("12-03", "12-21");
        when(clock.instant()).thenReturn(Instant.parse("2026-12-21T00:00:10Z"));
        if (path.equals("cache")) {
            when(store.cachedQuote("live-paper", "005930")).thenReturn(Optional.of(data));
        } else {
            when(store.cachedQuote("live-paper", "005930")).thenThrow(new IllegalStateException("offline"));
            when(store.persistedQuote("live-paper", "005930")).thenReturn(Optional.of(data));
        }
        when(store.previousClose("live-paper", "005930", day))
                .thenReturn(Optional.of(
                        new PreviousClose("live-paper", "005930", day, day.minusDays(3), new BigDecimal("73000"))));
        mvc.perform(get("/api/v1/quotes/005930" + (path.equals("snapshot") ? "/snapshot" : "")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("status").value("fresh"))
                .andExpect(jsonPath("previousCloseStatus").value("AVAILABLE"))
                .andExpect(jsonPath("previousClose").value("73000"))
                .andExpect(jsonPath("previousCloseDate").value("2026-12-18"))
                .andExpect(jsonPath("changeAmount").value("2000"))
                .andExpect(jsonPath("changeRate").value("2.74"))
                .andExpect(jsonPath("direction").value("UP"));
        verify(store).previousClose(anyString(), anyString(), any());
        if (path.equals("snapshot")) verify(store, never()).cachedQuote(any(), any());
        if (path.equals("cache")) verify(store, never()).persistedQuote(any(), any());
    }

    @ParameterizedTest
    @CsvSource({
        "cache,AVAILABLE",
        "cache,UNAVAILABLE",
        "snapshot,AVAILABLE",
        "snapshot,UNAVAILABLE",
        "mysql,MISSING",
        "mysql,INVALID"
    })
    void rechecksFreshnessAfterSlowCloseLookup(String path, String outcome) throws Exception {
        var tick = Instant.parse("2026-12-03T00:00:00Z");
        var time = new AtomicReference<>(tick.plusSeconds(29));
        when(clock.instant()).thenAnswer(call -> time.get());
        var data = Optional.of(quote("005930", tick.toString()));
        if (path.equals("cache")) {
            when(store.cachedQuote(any(), any())).thenReturn(data);
        } else {
            when(store.persistedQuote(any(), any())).thenReturn(data);
        }
        var day = LocalDate.parse("2026-12-03");
        when(store.previousClose("live-paper", "005930", day)).thenAnswer(call -> {
            time.set(tick.plusSeconds(31));
            if (outcome.equals("UNAVAILABLE")) throw new QueryTimeoutException("timeout");
            if (outcome.equals("MISSING")) return Optional.empty();
            var prior = outcome.equals("INVALID") ? day : day.minusDays(1);
            return Optional.of(new PreviousClose("live-paper", "005930", day, prior, new BigDecimal("123450")));
        });
        var failures = metrics.counter("market.previous.close.failures");
        double before = failures.count();
        mvc.perform(get("/api/v1/quotes/005930" + (path.equals("snapshot") ? "/snapshot" : "")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("price").value("123456"))
                .andExpect(jsonPath("asOf").value(tick.toString()))
                .andExpect(jsonPath("status").value("stale"))
                .andExpect(jsonPath("previousCloseStatus").value(outcome));
        verify(store).previousClose(any(), any(), any());
        assertEquals(before + (outcome.equals("UNAVAILABLE") ? 1 : 0), failures.count());
    }

    @Test
    void staleTickUsesItsKoreanTradingDayAndRegisteredHolidayGap() throws Exception {
        now();
        var day = LocalDate.parse("2026-01-02");
        when(store.persistedQuote(any(), any())).thenReturn(Optional.of(quote("005930", "2026-01-01T23:59:00Z")));
        when(store.previousClose("live-paper", "005930", day))
                .thenReturn(Optional.of(new PreviousClose(
                        "live-paper", "005930", day, LocalDate.parse("2025-12-30"), new BigDecimal("123456"))));
        mvc.perform(get("/api/v1/quotes/005930"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("status").value("stale"))
                .andExpect(jsonPath("previousCloseDate").value("2025-12-30"))
                .andExpect(jsonPath("changeRate").value("0.00"))
                .andExpect(jsonPath("direction").value("FLAT"));
    }

    @Test
    void closeFailureDoesNotHideCachedQuoteOrExposeDatabaseDetails() throws Exception {
        now();
        when(store.cachedQuote(any(), any())).thenReturn(Optional.of(quote("005930", "2026-12-03T00:00:00Z")));
        when(store.previousClose(any(), any(), any())).thenThrow(new DataAccessResourceFailureException("private"));
        mvc.perform(get("/api/v1/quotes/005930"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("previousCloseStatus").value("UNAVAILABLE"))
                .andExpect(jsonPath("price").value("123456"))
                .andExpect(jsonPath("changeAmount").isEmpty())
                .andExpect(
                        content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("private"))));
        verify(store, never()).persistedQuote(any(), any());
    }

    @Test
    void rejectsCrossScopeAndInvalidReferences() throws Exception {
        now();
        var day = LocalDate.parse("2026-12-03");
        var prior = day.minusDays(1);
        when(store.cachedQuote(any(), any())).thenReturn(Optional.of(quote("005930", "2026-12-03T00:00:00Z")));
        for (var ref : List.of(
                new PreviousClose("replay-demo", "005930", day, prior, BigDecimal.ONE),
                new PreviousClose("live-paper", "000660", day, prior, BigDecimal.ONE),
                new PreviousClose("live-paper", "005930", prior, prior.minusDays(1), BigDecimal.ONE),
                new PreviousClose("live-paper", "005930", day, day, BigDecimal.ONE),
                new PreviousClose("live-paper", "005930", day, day.plusDays(1), BigDecimal.ONE),
                new PreviousClose("live-paper", "005930", day, prior, BigDecimal.ZERO))) {
            when(store.previousClose(any(), any(), any())).thenReturn(Optional.of(ref));
            mvc.perform(get("/api/v1/quotes/005930"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("previousCloseStatus").value("INVALID"))
                    .andExpect(jsonPath("previousClose").isEmpty())
                    .andExpect(jsonPath("direction").isEmpty());
        }
    }

    @Test
    void wrongSymbolCacheCannotLeakIntoAnotherStock() throws Exception {
        now();
        when(store.cachedQuote(anyString(), anyString()))
                .thenReturn(Optional.of(quote("000660", "2026-12-03T00:00:00Z")));
        when(store.persistedQuote("live-paper", "005930"))
                .thenReturn(Optional.of(quote("005930", "2026-12-03T00:00:01Z")));
        mvc.perform(get("/api/v1/quotes/005930"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("symbol").value("005930"));
    }

    @Test
    void brokenRedisFallsBackToDatabaseWithoutChangingSourceTime() throws Exception {
        now();
        when(store.cachedQuote(anyString(), anyString())).thenThrow(new IllegalStateException("offline"));
        when(store.persistedQuote(anyString(), anyString()))
                .thenReturn(Optional.of(quote("005930", "2026-12-02T00:00:00Z")));
        mvc.perform(get("/api/v1/quotes/005930"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("status").value("stale"))
                .andExpect(jsonPath("asOf").value("2026-12-02T00:00:00Z"));
    }

    @Test
    void emptyAndUnavailableAreDifferentAndNoExceptionsLeak() throws Exception {
        when(store.cachedQuote(anyString(), anyString())).thenReturn(Optional.empty());
        when(store.persistedQuote(anyString(), anyString())).thenReturn(Optional.empty());
        mvc.perform(get("/api/v1/quotes/005930"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("code").value("QUOTE_NOT_FOUND"));
        when(store.persistedQuote(anyString(), anyString()))
                .thenThrow(new IllegalStateException("private connection information"));
        mvc.perform(get("/api/v1/quotes/005930"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(
                        content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("private"))));
    }

    @Test
    void futureDataIsNeverFresh() throws Exception {
        now();
        when(store.cachedQuote(anyString(), anyString()))
                .thenReturn(Optional.of(quote("005930", "2026-12-03T00:01:00Z")));
        mvc.perform(get("/api/v1/quotes/005930"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("status").value("future"))
                .andExpect(jsonPath("previousCloseStatus").value("NOT_APPLICABLE"));
        verify(store, never()).previousClose(any(), any(), any());
    }

    @Test
    void actualPipelineMinutePayloadAggregatesWithoutFillingMissingMinutes() throws Exception {
        String first =
                """
            {"start":"2026-12-03T00:00:00Z","intervalSeconds":60,"open":"90","high":"110","low":"90","close":"110","volume":2,"version":2,"source":"kis-ticks","status":"provisional","coverage":"unknown"}
            """;
        String next = first.replace("00:00:00Z", "00:02:00Z")
                .replace("\"90\"", "\"120\"")
                .replace("\"110\"", "\"120\"");
        when(store.minuteBars(anyString(), anyString(), any(), any())).thenReturn(List.of(first, next));
        mvc.perform(get("/api/v1/bars/005930")
                        .param("start", "2026-12-03T00:00:00Z")
                        .param("end", "2026-12-03T00:05:00Z")
                        .param("intervalMinutes", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("bars.length()").value(1))
                .andExpect(jsonPath("bars[0].open").value("90"))
                .andExpect(jsonPath("bars[0].high").value("120"))
                .andExpect(jsonPath("bars[0].close").value("120"))
                .andExpect(jsonPath("bars[0].volume").value(4))
                .andExpect(jsonPath("bars[0].observedMinutes").value(2))
                .andExpect(jsonPath("bars[0].coverage").value("unknown"));
    }

    @Test
    void invalidRangeNeverQueriesDatabase() throws Exception {
        mvc.perform(get("/api/v1/bars/005930")
                        .param("start", "2026-12-03T00:01:00Z")
                        .param("end", "2026-12-03T00:05:00Z")
                        .param("intervalMinutes", "5"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(store);
    }
}
