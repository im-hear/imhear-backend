package com.imhear.backend.domain.market;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.imhear.backend.domain.market.controller.MarketApiErrorCode;
import com.imhear.backend.domain.market.exception.MarketErrorCode;
import com.imhear.backend.global.error.ApiProblemCatalog;
import com.imhear.backend.global.error.ApiProblemType;
import com.imhear.backend.global.error.GlobalExceptionHandler;
import fixtures.errors.BusinessFixtures;
import fixtures.errors.MarketDefinitionFixtures.FailureController;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@SpringBootTest
@AutoConfigureMockMvc
@Import(MarketErrorDefinitionTests.OtherDomainConfiguration.class)
class MarketErrorDefinitionTests {
    private static final String OTHER_ERROR_CODE = "TEST_NON_MARKET_REJECTION";

    @Autowired
    ApplicationContext context;

    @Autowired
    MockMvc mvc;

    @Test
    void everyDomainReasonHasExactlyOnePublicMapping() {
        assertThat(Arrays.stream(MarketApiErrorCode.values())
                        .map(MarketApiErrorCode::reason)
                        .toList())
                .doesNotHaveDuplicates()
                .containsExactlyInAnyOrderElementsOf(EnumSet.allOf(MarketErrorCode.class));
        new GlobalExceptionHandler(List.of(ApiProblemCatalog.of(MarketApiErrorCode.values())));
    }

    @Test
    void definitionsAreNotRegisteredAndExistingMarketResponsesRemainUnchanged() throws Exception {
        var catalogs = context.getBeansOfType(ApiProblemCatalog.class).values();
        assertThat(catalogs).isNotEmpty();
        var registered = catalogs.stream()
                .flatMap(catalog -> catalog.entries().stream())
                .map(ApiProblemType::code)
                .toList();
        assertThat(registered).contains(OTHER_ERROR_CODE);
        assertThat(registered)
                .doesNotContainAnyElementsOf(Arrays.stream(MarketErrorCode.values())
                        .map(MarketErrorCode::code)
                        .toList());
        mvc.perform(get("/api/v1/quotes/005930"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("MARKET_UNAVAILABLE"))
                .andExpect(jsonPath("$.message").isString())
                .andExpect(jsonPath("$.detail").doesNotExist());
        mvc.perform(get("/api/v1/quotes/invalid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_MARKET_QUERY"));
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class OtherDomainConfiguration {
        @Bean
        ApiProblemCatalog marketDefinitionOtherDomainTestCatalog() {
            return ApiProblemCatalog.of(
                    new BusinessFixtures.PublicError(OTHER_ERROR_CODE, HttpStatus.CONFLICT, "다른 도메인 테스트 오류", false));
        }
    }

    @ParameterizedTest
    @CsvSource({
        "MARKET_SYMBOL_INVALID,400",
        "QUOTE_NOT_FOUND,404",
        "MARKET_STORE_UNAVAILABLE,503",
        "MARKET_QUOTE_DATA_INVALID,500",
        "STREAM_CAPACITY,429"
    })
    void definitionsCanBeUsedByAnExplicitlyRegisteredFutureBoundary(MarketErrorCode reason, int status)
            throws Exception {
        var controller = new FailureController();
        controller.reason = reason;
        var explicit = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(
                        new GlobalExceptionHandler(List.of(ApiProblemCatalog.of(MarketApiErrorCode.values()))))
                .build();
        explicit.perform(get("/contract/market-definition"))
                .andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value(reason.code()))
                .andExpect(jsonPath("$.retryable").value(false));
    }
}
