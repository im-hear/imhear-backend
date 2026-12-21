package com.imhear.backend.domain.market;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

@EnabledIfEnvironmentVariable(named = "PIPELINE_INTEGRATION", matches = "true")
@SpringBootTest(
        properties = {
            "market.pipeline.enabled=true",
            "market.pipeline.dataset=replay-kiwoom-be16",
            "market.pipeline.allow-replay=true",
            "market.pipeline.db-url=jdbc:mysql://127.0.0.1:13306/market_data?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true&connectTimeout=2000&socketTimeout=3000",
            "market.pipeline.db-user=market_data",
            "market.pipeline.db-password=local-development-only"
        })
@AutoConfigureMockMvc
class KiwoomPipelineIntegrationTests {
    @Autowired
    MockMvc mvc;

    @Test
    void databaseSnapshotRecoversPriceMissingFromRedis() throws Exception {
        mvc.perform(get("/api/v1/quotes/005930"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("price").value("90"));
        mvc.perform(get("/api/v1/quotes/005930/snapshot"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("price").value("120"))
                .andExpect(jsonPath("source").value("kiwoom-ticks"))
                .andExpect(jsonPath("orderKey").value("202612070002000000000000000000000003"));
        mvc.perform(get("/api/v1/quotes/000660"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("price").value("120"));
        mvc.perform(get("/api/v1/bars/005930")
                        .param("start", "2026-12-07T00:00:00Z")
                        .param("end", "2026-12-07T00:05:00Z")
                        .param("intervalMinutes", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("bars[0].open").value("90"))
                .andExpect(jsonPath("bars[0].close").value("120"))
                .andExpect(jsonPath("bars[0].volume").value(3))
                .andExpect(jsonPath("bars[0].observedMinutes").value(2));
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledIfSystemProperty(named = "market.benchmark", matches = "true")
    void measureSnapshotWithRealMysql() throws Exception {
        for (int i = 0; i < 30; i++) {
            mvc.perform(get("/api/v1/quotes/005930/snapshot")).andExpect(status().isOk());
        }
        long[] times = new long[200];
        for (int i = 0; i < times.length; i++) {
            long begin = System.nanoTime();
            mvc.perform(get("/api/v1/quotes/005930/snapshot"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("price").value("120"));
            times[i] = System.nanoTime() - begin;
        }
        java.util.Arrays.sort(times);
        System.out.printf(
                "BENCH snapshot-mvc-mysql n=200 p50=%.3fms p95=%.3fms errors=0%n", times[100] / 1e6, times[190] / 1e6);
    }
}
