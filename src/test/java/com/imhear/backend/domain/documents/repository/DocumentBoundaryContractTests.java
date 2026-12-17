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

    record InvalidMetadata(String kind, String column, Object value, String reason) {}

    @TestFactory
    Stream<DynamicTest> sourceMetadataHasPreciseReasons() {
        return List.of(
                        new InvalidMetadata("news", "document_id", "g".repeat(64), "NEWS_DOCUMENT_ID_INVALID"),
                        new InvalidMetadata("news", "summary_type", "ai-summary", "NEWS_SUMMARY_TYPE_INVALID"),
                        new InvalidMetadata("news", "summary", "a".repeat(20001), "NEWS_SUMMARY_TOO_LONG"),
                        new InvalidMetadata("news", "title", "", "DOCUMENT_TITLE_INVALID"),
                        new InvalidMetadata("news", "published_at", null, "DOCUMENT_TIMESTAMP_INVALID"),
                        new InvalidMetadata("news", "last_collected_at", null, "DOCUMENT_TIMESTAMP_INVALID"),
                        new InvalidMetadata("news", "revision", 0, "DOCUMENT_REVISION_INVALID"),
                        new InvalidMetadata("disclosures", "receipt_no", "bad", "DISCLOSURE_RECEIPT_NO_INVALID"),
                        new InvalidMetadata("disclosures", "title", "", "DOCUMENT_TITLE_INVALID"),
                        new InvalidMetadata("disclosures", "receipt_date", null, "DISCLOSURE_DATE_INVALID"),
                        new InvalidMetadata("disclosures", "last_collected_at", null, "DOCUMENT_TIMESTAMP_INVALID"),
                        new InvalidMetadata("disclosures", "revision", 0, "DOCUMENT_REVISION_INVALID"))
                .stream()
                .map(item -> DynamicTest.dynamicTest(
                        item.kind() + ":" + item.column(),
                        () -> verify(
                                new Case(
                                        item.reason(),
                                        item.kind(),
                                        Collections.singletonMap(item.column(), item.value()),
                                        false),
                                item.reason())));
    }

    private static void verify(Case item) throws Exception {
        verify(item, null);
    }

    private static void verify(Case item, String expectedReason) throws Exception {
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
        item.patch().forEach((field, value) -> values.put(columns.getOrDefault(field, field), value));
        ResultSet rs = mock(ResultSet.class);
        when(rs.getString(anyString())).thenAnswer(invocation -> values.get(invocation.getArgument(0)));
        when(rs.getInt("revision")).thenReturn((Integer) values.getOrDefault("revision", 1));
        when(rs.getObject(anyString(), eq(OffsetDateTime.class)))
                .thenAnswer(
                        call -> values.getOrDefault(call.getArgument(0), OffsetDateTime.parse("2026-12-14T00:00:00Z")));
        when(rs.getObject("receipt_date", LocalDate.class))
                .thenReturn((LocalDate) values.getOrDefault("receipt_date", LocalDate.parse("2026-12-14")));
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
            if (kind == DocumentQuery.Kind.NEWS) {
                repository.news(query);
            } else {
                repository.disclosures(query);
            }
        };
        if (item.valid()) {
            assertThatCode(read).doesNotThrowAnyException();
        } else {
            assertThatThrownBy(read).isInstanceOfSatisfying(DocumentFailure.class, error -> {
                assertThat(error.code()).isEqualTo("DOCUMENT_DATA_INVALID");
                String field = item.patch().keySet().iterator().next();
                String reason = expectedReason != null
                        ? expectedReason
                        : switch (field) {
                            case "originalUrl" -> "NEWS_ORIGINAL_URL_INVALID";
                            case "providerUrl" -> "NEWS_PROVIDER_URL_INVALID";
                            case "contentHash" -> "NEWS_CONTENT_HASH_INVALID";
                            case "summaryContentHash" -> "NEWS_SUMMARY_HASH_INVALID";
                            case "corpCode" -> "DISCLOSURE_CORP_CODE_INVALID";
                            default -> throw new AssertionError("Unknown contract field");
                        };
                assertThat(error.reason().name()).isEqualTo(reason);
            });
        }
    }
}
