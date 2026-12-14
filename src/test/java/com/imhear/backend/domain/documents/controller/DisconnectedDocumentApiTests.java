package com.imhear.backend.domain.documents.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = "documents.store.enabled=false")
@AutoConfigureMockMvc
class DisconnectedDocumentApiTests {
    @Autowired
    MockMvc mvc;

    @Test
    void databaseIsOptionalForStartupButNotReportedAsEmptySuccess() throws Exception {
        mvc.perform(get("/api/v1/news").param("symbol", "005930"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("code").value("DOCUMENTS_UNAVAILABLE"));
        mvc.perform(get("/api/v1/disclosures").param("symbol", "005930")).andExpect(status().isServiceUnavailable());
        mvc.perform(get("/api/v1/companies").param("query", "삼성"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("code").value("DOCUMENTS_UNAVAILABLE"));
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }
}
