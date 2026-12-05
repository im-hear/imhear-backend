package com.imhear.backend;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.imhear.backend.market.PipelineStore;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class MarketQuoteContractTests {
    @Autowired
    MockMvc mvc;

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
                .andExpect(jsonPath("previousClose").isEmpty());
        verify(store, never()).persistedQuote(anyString(), anyString());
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
                .andExpect(jsonPath("status").value("future"));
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
