package com.imhear.backend.global.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import fixtures.errors.BusinessFixtures;
import fixtures.errors.ErrorFixtures.BaselineAdvice;
import fixtures.errors.ErrorFixtures.PerformanceController;
import fixtures.errors.ValidationFixtures;
import java.nio.file.*;
import java.util.*;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

/** DB·네트워크를 제외한 MVC 오류 정규화 비용만 비교한다. 수치는 전체 API SLO가 아니다. */
class ErrorHandlingPerformanceTests {
    @Test
    void recordsMvcBoundaryCostBeforeAndAfter() throws Exception {
        var baseline = MockMvcBuilders.standaloneSetup(new PerformanceController())
                .setControllerAdvice(new BaselineAdvice())
                .build();
        var current = MockMvcBuilders.standaloneSetup(new PerformanceController())
                .setControllerAdvice(new GlobalExceptionHandler(java.util.List.of()))
                .build();
        List<String> rows = new ArrayList<>();
        rows.add("round,scenario,implementation,p50Ms,p95Ms");
        for (int round = 1; round <= 3; round++) {
            for (String query : List.of("?limit=1", "?limit=invalid")) {
                String scenario = query.endsWith("invalid") ? "mvc400" : "healthy200";
                if (round % 2 == 0) {
                    rows.add(measure(round, scenario, "current", current, query));
                    rows.add(measure(round, scenario, "baseline", baseline, query));
                } else {
                    rows.add(measure(round, scenario, "baseline", baseline, query));
                    rows.add(measure(round, scenario, "current", current, query));
                }
            }
        }
        try (var validator = new LocalValidatorFactoryBean()) {
            validator.afterPropertiesSet();
            var business = MockMvcBuilders.standaloneSetup(
                            new BusinessFixtures.BusinessController(new BusinessFixtures.BusinessService()))
                    .setControllerAdvice(new GlobalExceptionHandler(List.of(BusinessFixtures.members())))
                    .build();
            var validation = MockMvcBuilders.standaloneSetup(new ValidationFixtures.ValidationController())
                    .setValidator(validator)
                    .setControllerAdvice(new GlobalExceptionHandler(List.of()))
                    .build();
            for (int round = 1; round <= 3; round++) {
                rows.add(measurePath(
                        round, "business404", "current", business, () -> get("/contract/business/member"), 404));
                rows.add(measurePath(
                        round,
                        "validation400",
                        "current",
                        validation,
                        () -> post("/contract/validation/body")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"name\":\"\",\"quantity\":0}"),
                        400));
            }
        }
        Files.createDirectories(Path.of("target/performance"));
        Files.write(Path.of("target/performance/global-errors.csv"), rows);
        rows.forEach(System.out::println);
    }

    private static String measure(int round, String scenario, String implementation, MockMvc mvc, String query)
            throws Exception {
        int expected = query.endsWith("invalid") ? 400 : 200;
        return measurePath(
                round, scenario, implementation, mvc, () -> get("/performance/error-boundary" + query), expected);
    }

    private static String measurePath(
            int round,
            String scenario,
            String implementation,
            MockMvc mvc,
            Supplier<MockHttpServletRequestBuilder> request,
            int expected)
            throws Exception {
        for (int i = 0; i < 100; i++) mvc.perform(request.get()).andReturn();
        long[] timings = new long[300];
        for (int i = 0; i < timings.length; i++) {
            long start = System.nanoTime();
            var response = mvc.perform(request.get()).andReturn().getResponse();
            timings[i] = System.nanoTime() - start;
            assertThat(response.getStatus()).isEqualTo(expected);
        }
        Arrays.sort(timings);
        return String.format(
                Locale.ROOT,
                "%d,%s,%s,%.6f,%.6f",
                round,
                scenario,
                implementation,
                timings[149] / 1e6,
                timings[284] / 1e6);
    }
}
