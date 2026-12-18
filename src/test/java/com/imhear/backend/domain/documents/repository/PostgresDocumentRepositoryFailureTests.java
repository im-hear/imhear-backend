package com.imhear.backend.domain.documents.repository;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.imhear.backend.domain.documents.domain.CompanyQuery;
import com.imhear.backend.domain.documents.domain.DocumentQuery;
import com.imhear.backend.domain.documents.exception.DocumentFailure;
import java.sql.SQLException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.dao.*;
import org.springframework.jdbc.BadSqlGrammarException;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.*;

class PostgresDocumentRepositoryFailureTests {
    @Test
    void everyReadPathPreservesCausesAndDistinguishesTemporaryFromInternalFailures() {
        for (DataAccessException failure : List.of(
                new QueryTimeoutException("private"),
                new BadSqlGrammarException("query", "private SQL", new SQLException("secret", "42703")),
                new DataAccessResourceFailureException("unknown"))) {
            var jdbc = mock(NamedParameterJdbcTemplate.class);
            doThrow(failure)
                    .when(jdbc)
                    .query(
                            anyString(),
                            any(SqlParameterSource.class),
                            org.mockito.ArgumentMatchers.<RowMapper<Object>>any());
            var store = new PostgresDocumentRepository(jdbc);
            var expected =
                    failure instanceof QueryTimeoutException ? "STORE_TEMPORARILY_UNAVAILABLE" : "STORE_QUERY_FAILED";
            for (Runnable read : List.<Runnable>of(
                    () -> store.companies(CompanyQuery.parse("삼성", 10)),
                    () -> store.news(DocumentQuery.parse(DocumentQuery.Kind.NEWS, "005930", 20, null)),
                    () -> store.disclosures(DocumentQuery.parse(DocumentQuery.Kind.DISCLOSURES, "005930", 20, null)))) {
                assertThatThrownBy(read::run).isInstanceOfSatisfying(DocumentFailure.class, error -> {
                    org.assertj.core.api.Assertions.assertThat(error.reason().name())
                            .isEqualTo(expected);
                    org.assertj.core.api.Assertions.assertThat(error.getCause()).isSameAs(failure);
                });
            }
        }
    }

    @Test
    void unclassifiedMappingFailuresKeepDatasetContextAndCause() {
        var jdbc = mock(NamedParameterJdbcTemplate.class);
        var cause = new IllegalArgumentException("private-source");
        doThrow(cause)
                .when(jdbc)
                .query(
                        anyString(),
                        any(SqlParameterSource.class),
                        org.mockito.ArgumentMatchers.<RowMapper<Object>>any());
        var repository = new PostgresDocumentRepository(jdbc);
        record Read(String reason, Runnable action) {}
        var news = DocumentQuery.parse(DocumentQuery.Kind.NEWS, "005930", 20, null);
        var disclosure = DocumentQuery.parse(DocumentQuery.Kind.DISCLOSURES, "005930", 20, null);
        for (var read : List.of(
                new Read("COMPANY_RECORD_INVALID", () -> repository.companies(CompanyQuery.parse("삼성", 10))),
                new Read("NEWS_RECORD_INVALID", () -> repository.news(news)),
                new Read("DISCLOSURE_RECORD_INVALID", () -> repository.disclosures(disclosure)))) {
            assertThatThrownBy(read.action()::run).isInstanceOfSatisfying(DocumentFailure.class, error -> {
                org.assertj.core.api.Assertions.assertThat(error.reason().name())
                        .isEqualTo(read.reason());
                org.assertj.core.api.Assertions.assertThat(error.code()).isEqualTo("DOCUMENT_DATA_INVALID");
                org.assertj.core.api.Assertions.assertThat(error.getCause()).isSameAs(cause);
                org.assertj.core.api.Assertions.assertThat(error.getMessage()).doesNotContain("private-source");
            });
        }
    }
}
