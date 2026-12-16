package com.imhear.backend.global.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.sql.SQLException;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.ConversionNotSupportedException;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageNotWritableException;
import org.springframework.jdbc.BadSqlGrammarException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.request.ServletWebRequest;

class GlobalExceptionHandlerTests {
    private MockMvc mvc;
    private final FailureController controller = new FailureController();

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler(java.util.List.of()))
                .build();
    }

    @Test
    void missingAndMismatchedInputsAreSafe400Responses() throws Exception {
        for (String suffix : List.of("", "?limit=private-secret")) {
            mvc.perform(get("/contract/input" + suffix))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                    .andExpect(jsonPath("$.retryable").value(false))
                    .andExpect(jsonPath("$.instance").value(org.hamcrest.Matchers.startsWith("urn:uuid:")))
                    .andExpect(content()
                            .string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("private-secret"))));
        }
    }

    @Test
    void frameworkStatusesAndHeadersSurviveNormalization() throws Exception {
        mvc.perform(post("/contract/input"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().string(HttpHeaders.ALLOW, org.hamcrest.Matchers.containsString("GET")))
                .andExpect(jsonPath("$.status").value(405))
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(get("/contract/input?limit=1").accept(MediaType.APPLICATION_XML))
                .andExpect(status().isNotAcceptable())
                .andExpect(jsonPath("$.status").value(406));
        mvc.perform(post("/contract/body").contentType(MediaType.TEXT_PLAIN).content("secret"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.status").value(415));
    }

    static List<RuntimeException> internalFailures() {
        return List.of(
                new HttpMessageNotWritableException("private-secret SQL"),
                new ConversionNotSupportedException("private-secret", Integer.class, new IllegalStateException()),
                new IllegalStateException("private-secret SQL"));
    }

    @ParameterizedTest
    @MethodSource("internalFailures")
    void mvcAndUnknownServerErrorsAreNotUserInputErrors(RuntimeException error) throws Exception {
        controller.failure = error;
        var response = mvc.perform(get("/contract/failure?token=private-secret"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.retryable").value(false))
                .andExpect(jsonPath("$.instance").value(org.hamcrest.Matchers.startsWith("urn:uuid:")))
                .andExpect(jsonPath("$.traceId").isNotEmpty())
                .andReturn()
                .getResponse();
        assertThat(response.getContentAsString())
                .doesNotContain("private-secret", "SQL", error.getClass().getName());
        assertThat(response.getContentAsString()).contains(response.getHeader("X-Trace-Id"));
    }

    static List<DataAccessException> permanentDatabaseFailures() {
        return List.of(
                new BadSqlGrammarException("select", "private SQL", new SQLException("secret", "42703")),
                new DataAccessResourceFailureException("secret", new SQLException("secret", "28P01")),
                new DataIntegrityViolationException("secret", new SQLException("secret", "23505")),
                new DataAccessResourceFailureException("unknown"),
                DatabaseFailuresTests.unclassifiedSqlLeaf(null, false),
                DatabaseFailuresTests.unclassifiedSqlLeaf("", true),
                new QueryTimeoutException("misleading wrapper", new SQLException("secret", "42501")));
    }

    @ParameterizedTest
    @MethodSource("permanentDatabaseFailures")
    void permanentAndUnclassifiedDatabaseErrorsRemain500(DataAccessException error) throws Exception {
        controller.failure = error;
        mvc.perform(get("/contract/failure"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.retryable").value(false));
    }

    @Test
    void transientDependencyDoesNotAuthorizeRetryingAnUnknownWrite() throws Exception {
        controller.failure = new DataAccessResourceFailureException("secret", new SQLException("secret", "08006"));
        mvc.perform(get("/contract/failure"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("DEPENDENCY_UNAVAILABLE"))
                .andExpect(jsonPath("$.retryable").value(false));
    }

    @Test
    void committedResponseIsNotRewritten() throws Exception {
        var request = new MockHttpServletRequest();
        var response = new MockHttpServletResponse();
        response.getWriter().write("started");
        response.flushBuffer();
        var result = new GlobalExceptionHandler(java.util.List.of())
                .unexpected(new IllegalStateException("secret"), new ServletWebRequest(request, response));
        assertThat(result).isNull();
        assertThat(response.getContentAsString()).isEqualTo("started");
    }

    @Test
    void logsOnlySafeIdentifiersAndKeepsTheInternalCause() throws Exception {
        var logger = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(ApiProblems.class);
        var appender = new ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent>();
        appender.start();
        logger.addAppender(appender);
        var sql = new SQLException("private-secret SQL", "42703");
        controller.failure = new BadSqlGrammarException("private-task", "private-query", sql);
        try {
            var result = mvc.perform(get("/contract/failure?token=private-secret"))
                    .andExpect(status().isInternalServerError())
                    .andReturn();
            assertThat(controller.failure.getCause()).isSameAs(sql);
            assertThat(appender.list).hasSize(1);
            var event = appender.list.getFirst();
            assertThat(event.getFormattedMessage())
                    .contains("INTERNAL_ERROR", result.getResponse().getHeader("X-Trace-Id"))
                    .doesNotContain("private-secret", "private-task", "private-query");
            assertThat(event.getThrowableProxy()).isNull();
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    @Test
    void domainCatalogUsesTheSameSafeProblemWriter() {
        ApiProblemType type = new ApiProblemType() {
            public String code() {
                return "DOCUMENTS_UNAVAILABLE";
            }

            public org.springframework.http.HttpStatusCode status() {
                return org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE;
            }

            public String detail() {
                return "공개 안내";
            }

            public boolean retryable() {
                return true;
            }
        };
        var response = ApiProblems.response(
                type,
                new IllegalStateException("secret"),
                new ServletWebRequest(new MockHttpServletRequest(), new MockHttpServletResponse()));
        var body = (org.springframework.http.ProblemDetail) response.getBody();
        assertThat(body.getStatus()).isEqualTo(503);
        assertThat(body.getProperties())
                .containsEntry("code", "DOCUMENTS_UNAVAILABLE")
                .containsEntry("retryable", true);
        assertThat(response.getHeaders().getFirst("X-Trace-Id"))
                .isEqualTo(body.getProperties().get("traceId"));
    }

    @Test
    void sensitivePathSegmentsAreNotReflectedInTheOccurrenceIdentifier() throws Exception {
        var response = mvc.perform(get("/contract/secret/private-secret;token=private-secret"))
                .andExpect(status().isInternalServerError())
                .andReturn()
                .getResponse();
        assertThat(response.getContentAsString()).doesNotContain("private-secret");
        assertThat(response.getContentAsString()).contains("urn:uuid:" + response.getHeader("X-Trace-Id"));
    }

    @Test
    void frameworkServerStatusesRemainMeaningfulButNeverUseInvalidRequest() throws Exception {
        for (int code : List.of(502, 503)) {
            controller.failure = code == 503
                    ? new org.springframework.web.context.request.async.AsyncRequestTimeoutException()
                    : new org.springframework.web.server.ResponseStatusException(
                            org.springframework.http.HttpStatus.BAD_GATEWAY, "private-secret");
            mvc.perform(get("/contract/failure"))
                    .andExpect(status().is(code))
                    .andExpect(jsonPath("$.status").value(code))
                    .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                    .andExpect(jsonPath("$.retryable").value(false))
                    .andExpect(content()
                            .string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("private-secret"))));
        }
    }

    @Test
    void customCatalogLoggingUsesTheStableCodeAndNeverCallsToString() {
        var logger = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(ApiProblems.class);
        var appender = new ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent>();
        appender.start();
        logger.addAppender(appender);
        ApiProblemType type = new ApiProblemType() {
            public String code() {
                return "DOCUMENTS_UNAVAILABLE";
            }

            public org.springframework.http.HttpStatusCode status() {
                return org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE;
            }

            public String detail() {
                return "공개 안내";
            }

            public boolean retryable() {
                return false;
            }

            public String toString() {
                return "private-secret";
            }
        };
        try {
            ApiProblems.response(
                    type,
                    new IllegalStateException("private"),
                    new ServletWebRequest(new MockHttpServletRequest(), new MockHttpServletResponse()));
            assertThat(appender.list).hasSize(1);
            assertThat(appender.list.getFirst().getFormattedMessage())
                    .contains("code=DOCUMENTS_UNAVAILABLE")
                    .doesNotContain("private-secret");
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    @RestController
    static class FailureController {
        RuntimeException failure;

        @GetMapping("/contract/secret/{token}")
        String sensitivePath() {
            throw new IllegalStateException("private");
        }

        @GetMapping(value = "/contract/input", produces = MediaType.APPLICATION_JSON_VALUE)
        String input(@RequestParam int limit) {
            return "{}";
        }

        @PostMapping(value = "/contract/body", consumes = MediaType.APPLICATION_JSON_VALUE)
        String body(@RequestBody String body) {
            return "{}";
        }

        @GetMapping("/contract/failure")
        String fail() {
            throw failure;
        }
    }
}
