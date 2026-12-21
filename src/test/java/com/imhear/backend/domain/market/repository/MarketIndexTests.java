package com.imhear.backend.domain.market.repository;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.imhear.backend.domain.market.exception.MarketFailure;
import com.imhear.backend.domain.market.service.MarketIndexService;
import java.time.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest
@AutoConfigureMockMvc
class MarketIndexTests {
    private static final Instant NOW = Instant.parse("2026-12-21T01:00:00Z");
    private static final String DATA =
            """
        {"datas":[
        {"itemCode":"KOSDAQ","closePriceRaw":"701.25","fluctuationsRatioRaw":"-0.22","localTradedAt":"2026-12-21T10:00:00+09:00"},
        {"itemCode":"KOSPI","closePriceRaw":"3201.01","fluctuationsRatioRaw":"1.20","localTradedAt":"2026-12-21T09:59:59+09:00"}]}
        """;
    private final JsonMapper json = JsonMapper.builder().build();

    @MockitoBean
    NaverIndexReader reader;

    @Autowired
    MockMvc mvc;

    @Test
    void cacheExpiresAndDoesNotServeExpiredValues() {
        var clock = mock(Clock.class);
        when(clock.instant()).thenReturn(NOW);
        var service = new MarketIndexService(reader, clock);
        var data = NaverIndexReader.parse(json.readTree(DATA), NOW);
        when(reader.read(any()))
                .thenReturn(data)
                .thenThrow(MarketFailure.unavailable())
                .thenReturn(data);
        assertThat(service.current()).isSameAs(data);
        assertThat(service.current()).isSameAs(data);
        when(clock.instant()).thenReturn(NOW.plusSeconds(30));
        assertThatThrownBy(service::current).isInstanceOf(MarketFailure.class);
        assertThatThrownBy(service::current).isInstanceOf(MarketFailure.class);
        when(clock.instant()).thenReturn(NOW.plusSeconds(35));
        assertThat(service.current()).isSameAs(data);
        verify(reader, times(3)).read(any());
    }

    @Test
    void rejectsInvalidPairs() {
        for (var bad : new String[] {
            DATA.replace("KOSDAQ", "KOSPI"),
            DATA.replace("701.25", "0"),
            DATA.replace("-0.22", "NaN"),
            DATA.replace("10:00:00", "10:30:00"),
            DATA.replace("2026", "2025"),
            "{}"
        })
            assertThatThrownBy(() -> NaverIndexReader.parse(json.readTree(bad), NOW))
                    .isInstanceOf(MarketFailure.class);
    }

    @Test
    void publicEndpointReturnsSafeUnavailable() throws Exception {
        when(reader.read(any())).thenThrow(MarketFailure.unavailable());
        mvc.perform(get("/api/v1/market/indices"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("code").value("MARKET_UNAVAILABLE"));
    }

    @Test
    void readsBothSignedRatesAndOriginalTimes() {
        var values = NaverIndexReader.parse(json.readTree(DATA), NOW).indices();
        assertThat(values.getFirst().code()).isEqualTo("KOSPI");
        assertThat(values.getFirst().asOf()).isEqualTo(NOW.minusSeconds(1));
        assertThat(values.getLast().value()).isEqualTo("701.25");
        assertThat(values.getLast().changeRate()).isEqualTo("-0.22");
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "IMHEAR_INDEX_LIVE", matches = "true")
    void realProvider() {
        assertThat(new NaverIndexReader(new NaverMarketClient())
                        .read(Instant.now())
                        .indices())
                .hasSize(2);
    }
}
