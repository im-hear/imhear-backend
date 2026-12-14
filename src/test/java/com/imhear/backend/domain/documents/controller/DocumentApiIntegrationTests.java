package com.imhear.backend.domain.documents.controller;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.imhear.backend.domain.documents.DocumentPgFixture;
import java.time.Instant;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@EnabledIfEnvironmentVariable(named = "DOCUMENTS_INTEGRATION", matches = "true")
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class DocumentApiIntegrationTests {
    private static final DocumentPgFixture FIXTURE = new DocumentPgFixture();

    @Autowired
    MockMvc mvc;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("documents.store.enabled", () -> true);
        registry.add("documents.store.db-url", FIXTURE::readerUrl);
        registry.add("documents.store.db-user", FIXTURE::readerUser);
        registry.add("documents.store.db-password", FIXTURE::readerPassword);
    }

    @BeforeAll
    static void data() throws Exception {
        FIXTURE.start();
        FIXTURE.news(
                "a".repeat(64), "005930", "Company", "Stored search passage", Instant.parse("2026-12-14T01:00:00Z"));
    }

    @AfterAll
    static void cleanup() throws Exception {
        FIXTURE.close();
    }

    @Test
    void malformedSourceUrlIsNotExposedOrRetried() throws Exception {
        try (var update = FIXTURE.owner()
                .prepareStatement("UPDATE naver_news_documents SET original_url=? WHERE document_id=?")) {
            update.setString(1, "javascript:private-fixture-token");
            update.setString(2, "a".repeat(64));
            update.executeUpdate();
            try {
                mvc.perform(get("/api/v1/news").param("symbol", "005930"))
                        .andExpect(status().isServiceUnavailable())
                        .andExpect(jsonPath("code").value("DOCUMENT_DATA_INVALID"))
                        .andExpect(jsonPath("retryable").value(false))
                        .andExpect(content().string(not(containsString("private-fixture-token"))));
            } finally {
                update.setString(1, "https://example.test/" + "a".repeat(64));
                update.executeUpdate();
            }
        }
    }

    @Test
    void realPostgresDataIsAvailableThroughHttp() throws Exception {
        mvc.perform(get("/api/v1/news").param("symbol", "005930"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("items", hasSize(1)))
                .andExpect(jsonPath("items[0].summary").value("Stored search passage"))
                .andExpect(jsonPath("items[0].summaryType").value("provider-search-snippet"))
                .andExpect(jsonPath("items[0].publishedAt").value("2026-12-14T00:00:00Z"));
        mvc.perform(get("/api/v1/disclosures").param("symbol", "005930").param("limit", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("hasNext").value(true))
                .andExpect(jsonPath("items[0].receiptNo").value("20261214000002"))
                .andExpect(jsonPath("items[0].publishedDate").value("2026-12-14"))
                .andExpect(jsonPath("items[0].publishedAt").doesNotExist());
        mvc.perform(get("/api/v1/news").param("symbol", "999999"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("items", hasSize(0)));
    }
}
