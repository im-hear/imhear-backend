package com.imhear.backend.domain.documents.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.imhear.backend.domain.documents.dto.DocumentData;
import com.imhear.backend.domain.documents.exception.DocumentFailure;
import com.imhear.backend.domain.documents.repository.DocumentRepository;
import com.imhear.backend.global.error.ApiProblemCatalog;
import com.imhear.backend.global.error.BusinessException;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = "documents.store.enabled=false")
@AutoConfigureMockMvc
class DocumentApiTests {
    @Autowired
    MockMvc mvc;

    @MockitoBean
    DocumentRepository store;

    @Autowired
    List<ApiProblemCatalog> catalogs;

    @BeforeEach
    void emptyStore() {
        when(store.news(any())).thenReturn(List.of());
        when(store.disclosures(any())).thenReturn(List.of());
    }

    @Test
    void documentFailuresUseTheSharedBusinessBoundary() {
        assertThat(DocumentFailure.invalid("symbol")).isInstanceOf(BusinessException.class);
        assertThat(catalogs.stream()
                        .flatMap(catalog -> catalog.entries().stream())
                        .map(value -> value.code()))
                .contains("INVALID_DOCUMENT_QUERY", "DOCUMENTS_UNAVAILABLE", "DOCUMENT_DATA_INVALID");
    }

    @Test
    void successfulReadsAreNotStoredBySharedCaches() throws Exception {
        when(store.companies(any())).thenReturn(List.of());
        mvc.perform(get("/api/v1/companies").param("query", "삼성"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"));
        for (String path : List.of("/api/v1/news", "/api/v1/disclosures")) {
            mvc.perform(get(path).param("symbol", "005930"))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", "no-store"));
        }
    }

    @Test
    void emptyListIsNotAnUnavailableStore() throws Exception {
        mvc.perform(get("/api/v1/news").param("symbol", "005930"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("items", hasSize(0)))
                .andExpect(jsonPath("hasNext").value(false))
                .andExpect(jsonPath("nextCursor").isEmpty());
    }

    @Test
    void returnsTypedPassageAndAnOpaqueNextCursor() throws Exception {
        var now = Instant.parse("2026-12-14T00:00:00Z");
        var news = new DocumentData.News(
                "naver-news:" + "a".repeat(64),
                "005930",
                "Company",
                "Article",
                now,
                now,
                "naver-api-hub",
                "https://example.test/a",
                "https://provider.example.test/a",
                1,
                "a".repeat(64),
                "Search passage",
                "provider-search-snippet",
                "Company",
                now,
                "a".repeat(64));
        when(store.news(any())).thenReturn(List.of(news, news));
        mvc.perform(get("/api/v1/news").param("symbol", "005930").param("limit", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("items", hasSize(1)))
                .andExpect(jsonPath("items[0].summaryType").value("provider-search-snippet"))
                .andExpect(jsonPath("items[0].publishedAt").value("2026-12-14T00:00:00Z"))
                .andExpect(jsonPath("hasNext").value(true))
                .andExpect(jsonPath("nextCursor", not(emptyString())));
    }

    @Test
    void invalidQueriesHaveProblemDetailsAndNeverReachTheStore() throws Exception {
        mvc.perform(get("/api/v1/news"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("code").value("INVALID_DOCUMENT_QUERY"))
                .andExpect(jsonPath("fieldErrors[0].field").value("symbol"))
                .andExpect(jsonPath("fieldErrors[0].code").value("REQUIRED"))
                .andExpect(jsonPath("instance", startsWith("urn:uuid:")))
                .andExpect(header().exists("X-Trace-Id"))
                .andExpect(jsonPath("traceId").exists());
        mvc.perform(get("/api/v1/news").param("symbol", "005930").param("limit", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("fieldErrors[0].field").value("limit"));
        mvc.perform(get("/api/v1/disclosures").param("symbol", "005930").param("cursor", "invalid!"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("fieldErrors[0].field").value("cursor"))
                .andExpect(content().string(not(containsString("invalid!"))));
        mvc.perform(get("/api/v1/news").param("symbol", "005930").param("limit", "not-an-int"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("fieldErrors[0].field").value("limit"))
                .andExpect(jsonPath("fieldErrors[0].code").value("INVALID_VALUE"));
        verifyNoInteractions(store);
    }

    @Test
    void dependencyAndInternalFailuresAreSafeAndDistinct() throws Exception {
        when(store.news(any())).thenThrow(DocumentFailure.unavailable(new IllegalStateException("private-password")));
        mvc.perform(get("/api/v1/news").param("symbol", "005930"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("code").value("DOCUMENTS_UNAVAILABLE"))
                .andExpect(jsonPath("retryable").value(true))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().string(not(containsString("private-password"))));
        when(store.disclosures(any())).thenThrow(new IllegalStateException("private-database"));
        mvc.perform(get("/api/v1/disclosures").param("symbol", "005930"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("code").value("INTERNAL_ERROR"))
                .andExpect(content().string(not(containsString("private-database"))));
    }

    @Test
    void routingFailuresKeepTheirHttpStatusAndProblemContract() throws Exception {
        mvc.perform(
                        post("/api/v1/news")
                                .with(org.springframework.security.test.web.servlet.request
                                        .SecurityMockMvcRequestPostProcessors.csrf())
                                .with(org.springframework.security.test.web.servlet.request
                                        .SecurityMockMvcRequestPostProcessors.user("mvc-contract"))
                                .param("symbol", "005930"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("traceId").exists())
                .andExpect(header().string("Allow", containsString("GET")));
        mvc.perform(get("/api/v1/disclosures").param("symbol", "005930").accept("text/plain"))
                .andExpect(status().isNotAcceptable())
                .andExpect(jsonPath("code").value("INVALID_REQUEST"));
        verifyNoInteractions(store);
    }

    @Test
    void openApiDescribesBothReadEndpoints() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("paths['/api/v1/news'].get.summary").value("종목 뉴스 조회"))
                .andExpect(jsonPath("components.schemas.DocumentProblem.properties.fieldErrors")
                        .exists())
                .andExpect(jsonPath("paths['/api/v1/disclosures'].get.responses['503']")
                        .exists());
    }

    @org.junit.jupiter.api.Test
    void mvcInternalFailureIsNotInvalidUserInput() throws Exception {
        org.mockito.Mockito.when(store.news(org.mockito.ArgumentMatchers.any()))
                .thenThrow(new org.springframework.http.converter.HttpMessageNotWritableException("private SQL"));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                        "/api/v1/news?symbol=005930"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status()
                        .isInternalServerError())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                        .value("INTERNAL_ERROR"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.retryable")
                        .value(false));
    }
}
