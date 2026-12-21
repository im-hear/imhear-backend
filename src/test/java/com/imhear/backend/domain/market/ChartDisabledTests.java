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
class ChartDisabledTests {
    @Autowired
    MockMvc mvc;

    @Test
    void disabledPipelineDoesNotClaimEmptyHistory() throws Exception {
        mvc.perform(get("/api/v1/charts/005930?interval=WEEK&start=2024-02-29&end=2024-02-29"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("code").value("CHART_SOURCE_DISABLED"));
    }
}
