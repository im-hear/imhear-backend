package com.imhear.backend.domain.market;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

/** Reads fixtures emitted by the real Python pipeline; no database or Redis mocks. */
@EnabledIfEnvironmentVariable(named = "PIPELINE_INTEGRATION", matches = "true")
@SpringBootTest(
        properties = {
            "market.pipeline.enabled=true",
            "market.pipeline.dataset=replay-api-integration",
            "market.pipeline.allow-replay=true",
            "market.pipeline.db-url=jdbc:mysql://127.0.0.1:13306/market_data?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true&connectTimeout=2000&socketTimeout=3000",
            "market.pipeline.db-user=market_data",
            "market.pipeline.db-password=local-development-only"
        })
@AutoConfigureMockMvc
class PipelineIntegrationTests {
    @Autowired
    MockMvc mvc;

    @Test
    void readsPythonQuoteAndBarsFromActualStores() throws Exception {
        mvc.perform(get("/api/v1/quotes/005930"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("price").value("120"))
                .andExpect(jsonPath("asOf").value("2026-12-03T00:02:00Z"))
                .andExpect(jsonPath("status").value("sample"));
        // 000660 intentionally has no Redis entry: this exercises the JDBC fallback.
        mvc.perform(get("/api/v1/quotes/000660"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("price").value("120"));
        mvc.perform(get("/api/v1/bars/005930")
                        .param("start", "2026-12-03T00:00:00Z")
                        .param("end", "2026-12-03T00:05:00Z")
                        .param("intervalMinutes", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("bars[0].open").value("90"))
                .andExpect(jsonPath("bars[0].close").value("120"))
                .andExpect(jsonPath("bars[0].volume").value(3))
                .andExpect(jsonPath("bars[0].observedMinutes").value(2));
    }
}
