package com.imhear.backend.domain.documents.repository;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.imhear.backend.domain.documents.domain.DocumentQuery;
import com.imhear.backend.domain.documents.exception.DocumentFailure;
import java.sql.ResultSet;
import java.time.*;
import java.util.*;
import java.util.stream.Stream;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.*;
import tools.jackson.databind.json.JsonMapper;

class DocumentBoundaryContractTests {
    record Fixture(int version, List<Case> cases) {}

    record Case(String name, String kind, Map<String, Object> patch, boolean valid) {}

    @TestFactory
    Stream<DynamicTest> sameBoundaryCasesAsTheFrontend() throws Exception {
        try (var input = getClass().getResourceAsStream("/contracts/document-boundary-v1.json")) {
            Fixture fixture = JsonMapper.builder().build().readValue(input, Fixture.class);
            assertThat(fixture.version()).isEqualTo(1);
            return fixture.cases().stream().map(item -> DynamicTest.dynamicTest(item.name(), () -> verify(item)));
        }
    }

    private static void verify(Case item) throws Exception {
        var values = new HashMap<String, Object>(Map.ofEntries(
                Map.entry("document_id", "a".repeat(64)), Map.entry("fingerprint", "a".repeat(64)),
                Map.entry("title", "Stored title"), Map.entry("company_name", "삼성전자"),
                Map.entry("original_url", "https://example.com/a"),
                        Map.entry("provider_url", "https://provider.example.com/a"),
                Map.entry("summary", "Stored passage"), Map.entry("summary_type", "provider-search-snippet"),
                Map.entry("search_query", "삼성전자"), Map.entry("summary_content_hash", "a".repeat(64)),
                Map.entry("receipt_no", "20261214000001"), Map.entry("corp_code", "00126380")));
        var columns = Map.of(
                "originalUrl",
                "original_url",
                "providerUrl",
                "provider_url",
                "contentHash",
                "fingerprint",
                "summaryContentHash",
                "summary_content_hash",
                "corpCode",
                "corp_code");
        item.patch().forEach((field, value) -> values.put(columns.get(field), value));
        ResultSet rs = mock(ResultSet.class);
        when(rs.getString(anyString())).thenAnswer(invocation -> values.get(invocation.getArgument(0)));
        when(rs.getInt("revision")).thenReturn(1);
        when(rs.getObject(anyString(), eq(OffsetDateTime.class)))
                .thenReturn(OffsetDateTime.parse("2026-12-14T00:00:00Z"));
        when(rs.getObject("receipt_date", LocalDate.class)).thenReturn(LocalDate.parse("2026-12-14"));
        var jdbc = mock(NamedParameterJdbcTemplate.class);
        doAnswer(invocation -> {
                    RowMapper<?> mapper = invocation.getArgument(2);
                    return List.of(mapper.mapRow(rs, 0));
                })
                .when(jdbc)
                .query(
                        anyString(),
                        any(SqlParameterSource.class),
                        org.mockito.ArgumentMatchers.<RowMapper<Object>>any());
        var repository = new PostgresDocumentRepository(jdbc);
        org.assertj.core.api.ThrowableAssert.ThrowingCallable read = () -> {
            var kind = item.kind().equals("news") ? DocumentQuery.Kind.NEWS : DocumentQuery.Kind.DISCLOSURES;
            var query = DocumentQuery.parse(kind, "005930", 20, null);
            if (kind == DocumentQuery.Kind.NEWS) repository.news(query);
            else repository.disclosures(query);
        };
        if (item.valid()) assertThatCode(read).doesNotThrowAnyException();
        else
            assertThatThrownBy(read).isInstanceOfSatisfying(DocumentFailure.class, error -> assertThat(error.reason())
                    .isEqualTo(DocumentFailure.Reason.INVALID_DATA));
    }
}
