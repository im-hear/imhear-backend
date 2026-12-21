package com.imhear.backend.domain.market;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.imhear.backend.domain.market.domain.ChartRange;
import com.imhear.backend.domain.market.domain.DailyBar;
import com.imhear.backend.domain.market.repository.DailyBarRepository;
import java.time.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.InvalidDataAccessResourceUsageException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = "market.pipeline.dataset=live-kiwoom-paper")
@AutoConfigureMockMvc
class ChartApiTests {
    private static final String URL = "/api/v1/charts/005930?interval=DAY&start=2024-02-29&end=2024-02-29";

    @Autowired
    MockMvc mvc;

    @MockitoBean
    DailyBarRepository repository;

    @Test
    void anonymousReadUsesConfiguredDatasetAndPreservesPriceAndUtcTime() throws Exception {
        var date = LocalDate.parse("2024-02-29");
        var row = new DailyBar(date, 1, 999999999999L, 1, 2, 0, Instant.parse("2024-02-28T15:00:00Z"));
        when(repository.find(any(), any(), any())).thenReturn(List.of(row));
        mvc.perform(get(URL))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("dataset").value("live-kiwoom-paper"))
                .andExpect(jsonPath("interval").value("DAY"))
                .andExpect(jsonPath("source").value("kiwoom-rest-daily"))
                .andExpect(jsonPath("coverage").value("unknown"))
                .andExpect(jsonPath("adjusted").value(false))
                .andExpect(jsonPath("bars[0].startDate").value("2024-02-29"))
                .andExpect(jsonPath("bars[0].high").isString())
                .andExpect(jsonPath("bars[0].high").value("999999999999"))
                .andExpect(jsonPath("bars[0].status").value("provisional"))
                .andExpect(jsonPath("bars[0].fetchedAt").value("2024-02-28T15:00:00Z"))
                .andExpect(jsonPath("bars[0].volume").value(0));
        verify(repository).find("live-kiwoom-paper", "005930", new ChartRange(date, date));
        verifyNoMoreInteractions(repository);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "bad?interval=DAY&start=2024-01-01&end=2024-01-01",
                "005930?interval=HOUR&start=2024-01-01&end=2024-01-02",
                "005930?interval=DAY&start=2023-02-29&end=2024-01-02",
                "005930?interval=DAY&start=2024-02-01&end=2024-01-01",
                "005930?interval=DAY&start=2024-2-01&end=2024-02-02",
                "005930?interval=WEEK&start=2010-01-01&end=2025-01-01",
                "005930?interval=MONTH&end=2024-01-02",
                "005930?start=2024-01-01&end=2024-01-02"
            })
    void rejectsInvalidRequestBeforeQuery(String suffix) throws Exception {
        mvc.perform(get("/api/v1/charts/" + suffix))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("status").value(400))
                .andExpect(jsonPath("traceId").exists())
                .andExpect(jsonPath("retryable").value(false));
        verifyNoInteractions(repository);
    }

    @Test
    void separatesAbsentDataTimeoutAndSchemaFailure() throws Exception {
        when(repository.find(any(), any(), any()))
                .thenReturn(List.of())
                .thenThrow(new QueryTimeoutException("private_sql"))
                .thenThrow(new InvalidDataAccessResourceUsageException("private_sql"));
        mvc.perform(get(URL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("bars").isArray())
                .andExpect(jsonPath("bars").isEmpty());
        mvc.perform(get(URL))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("code").value("DEPENDENCY_UNAVAILABLE"))
                .andExpect(content()
                        .string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("private_sql"))));
        mvc.perform(get(URL))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("code").value("INTERNAL_ERROR"));
    }

    @Test
    void deniesAnonymousWritesAndNestedRoutes() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(URL))
                .andExpect(status().is4xxClientError());
        mvc.perform(get("/api/v1/charts/005930/private")).andExpect(status().isUnauthorized());
    }

    @Test
    void schemaDescribesPeriodAndMinuteBarsSeparately() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("paths['/api/v1/charts/{symbol}'].get.responses['503']")
                        .exists())
                .andExpect(jsonPath("components.schemas.PeriodChartBar.properties.observedDays")
                        .exists())
                .andExpect(jsonPath("components.schemas.Bar.properties.observedMinutes")
                        .exists());
    }
}
