package com.imhear.backend.domain.market;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class MarketApiTests {
    @Autowired
    MockMvc mvc;

    @Test
    void disconnectedPipelineIsUnavailableNotASamplePrice() throws Exception {
        mvc.perform(get("/api/v1/quotes/005930"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("code").value("MARKET_UNAVAILABLE"))
                .andExpect(header().string("Cache-Control", "no-store"));
    }

    @Test
    void invalidSymbolIsBadRequest() throws Exception {
        mvc.perform(get("/api/v1/quotes/ABC")).andExpect(status().isBadRequest());
    }

    @Test
    void excessiveOrUnalignedBarRangeIsBadRequest() throws Exception {
        mvc.perform(get("/api/v1/bars/005930")
                        .param("start", "2026-12-01T00:01:00Z")
                        .param("end", "2026-12-10T00:00:00Z")
                        .param("intervalMinutes", "5"))
                .andExpect(status().isBadRequest());
    }
}
