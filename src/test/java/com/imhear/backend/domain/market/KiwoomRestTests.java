package com.imhear.backend.domain.market;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.imhear.backend.domain.market.config.MarketSettings;
import com.imhear.backend.domain.market.repository.PipelineStore;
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
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(properties = "market.pipeline.dataset=live-kiwoom-paper")
@AutoConfigureMockMvc
class KiwoomRestTests {
    @Autowired
    MockMvc mvc;

    @MockitoBean
    PipelineStore store;

    @MockitoBean
    Clock clock;

    @Test
    void restSnapshotDoesNotInventTradeIdentityOrTime() throws Exception {
        when(store.persistedQuote("live-kiwoom-paper", "005930"))
                .thenReturn(Optional.of(KiwoomMarketTests.fixture("kiwoom-rest-quote")));
        for (String path : List.of("/api/v1/quotes/005930", "/api/v1/quotes/005930/snapshot")) {
            mvc.perform(get(path))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("source").value("kiwoom-rest-price"))
                    .andExpect(jsonPath("asOf").isEmpty())
                    .andExpect(jsonPath("orderKey").isEmpty())
                    .andExpect(jsonPath("sourceEventId").isEmpty())
                    .andExpect(jsonPath("receivedAt").value("2026-12-07T00:00:02Z"))
                    .andExpect(jsonPath("chartAsOf").value("2026-12-07T00:00:00Z"))
                    .andExpect(jsonPath("status").value("unverified"));
        }
    }

    @Test
    void restZeroVolumeAndLargeVersionArePreserved() throws Exception {
        var json = JsonMapper.builder().build();
        var bar = json.readTree(KiwoomMarketTests.fixture("kiwoom-rest-bars")).get(0);
        assertTrue(bar.path("version").asLong() > 9_007_199_254_740_991L);
        when(store.minuteBars(eq("live-kiwoom-paper"), eq("005930"), any(), any()))
                .thenReturn(List.of(bar.toString()));
        mvc.perform(get("/api/v1/bars/005930")
                        .param("start", "2026-12-07T00:00:00Z")
                        .param("end", "2026-12-07T00:01:00Z"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("source").value("kiwoom-rest-minute"))
                .andExpect(jsonPath("bars[0].volume").value(0))
                .andExpect(jsonPath("bars[0].revision").isString());
    }

    @Test
    void tickFreshnessUsesTradeTimeAndNotRecentReceipt() throws Exception {
        when(clock.instant()).thenReturn(Instant.parse("2026-12-07T00:01:00Z"));
        String tick =
                KiwoomMarketTests.fixture("kiwoom-tick").replace("replay-kiwoom-quote-example", "live-kiwoom-paper");
        when(store.persistedQuote("live-kiwoom-paper", "005930")).thenReturn(Optional.of(tick));
        mvc.perform(get("/api/v1/quotes/005930/snapshot"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("status").value("stale"))
                .andExpect(jsonPath("asOf").value("2026-12-07T00:00:01Z"));
    }

    @Test
    void datasetProviderMismatchAndInventedRestTimeAreRejected() throws Exception {
        String raw = KiwoomMarketTests.fixture("kiwoom-rest-quote");
        for (String invalid : List.of(
                raw.replace("kiwoom-rest-price", "kis-rest-price"),
                raw.replace("\"eventTime\": null", "\"eventTime\": \"2026-12-07T00:00:01Z\""))) {
            when(store.persistedQuote("live-kiwoom-paper", "005930")).thenReturn(Optional.of(invalid));
            mvc.perform(get("/api/v1/quotes/005930/snapshot")).andExpect(status().isServiceUnavailable());
        }
    }

    @Test
    void settingsAcceptLiveEnvironmentsButRequireReplayOptIn() {
        assertDoesNotThrow(() -> new MarketSettings("live-kiwoom-real", 30, false));
        assertDoesNotThrow(() -> new MarketSettings("live-real", 30, false));
        assertThrows(IllegalArgumentException.class, () -> new MarketSettings("replay-kiwoom-test", 30, false));
        assertThrows(IllegalArgumentException.class, () -> new MarketSettings("live-kiwoom-unknown", 30, false));
    }
}
