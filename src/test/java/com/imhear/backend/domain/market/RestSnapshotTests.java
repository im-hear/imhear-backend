package com.imhear.backend.domain.market;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.imhear.backend.domain.market.repository.PipelineStore;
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
class RestSnapshotTests {
    @Autowired
    MockMvc mvc;

    @MockitoBean
    PipelineStore store;

    @Test
    void restPriceDoesNotClaimFetchedTimeAsTradeTime() throws Exception {
        when(store.persistedQuote("live-paper", "005930"))
                .thenReturn(
                        Optional.of(
                                """
            {"schemaVersion":1,"dataset":"live-paper","market":"KRX","symbol":"005930",
             "price":"190900","eventTime":null,"receivedAt":"2026-12-05T14:00:00Z",
             "chartAsOf":"2026-12-04T06:30:00Z","source":"kis-rest-price",
             "eventId":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"}
            """));
        mvc.perform(get("/api/v1/quotes/005930"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("price").value("190900"))
                .andExpect(jsonPath("asOf").isEmpty())
                .andExpect(jsonPath("status").value("unverified"))
                .andExpect(jsonPath("source").value("kis-rest-price"))
                .andExpect(jsonPath("chartAsOf").value("2026-12-04T06:30:00Z"));
    }

    @Test
    void providerZeroVolumeMinuteRemainsAZeroVolumeMinute() throws Exception {
        when(store.minuteBars(
                        "live-paper",
                        "005930",
                        java.time.Instant.parse("2026-12-04T06:30:00Z"),
                        java.time.Instant.parse("2026-12-04T06:31:00Z")))
                .thenReturn(
                        List.of(
                                """
                    {"start":"2026-12-04T06:30:00Z","intervalSeconds":60,
                     "open":"188800","high":"188800","low":"188800","close":"188800",
                     "volume":0,"version":1,"source":"kis-rest-minute","status":"provisional","coverage":"unknown"}
                    """));
        mvc.perform(get("/api/v1/bars/005930")
                        .param("start", "2026-12-04T06:30:00Z")
                        .param("end", "2026-12-04T06:31:00Z"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("source").value("kis-rest-minute"))
                .andExpect(jsonPath("bars[0].volume").value(0));
    }
}
