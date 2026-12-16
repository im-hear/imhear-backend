package com.imhear.backend.domain.documents.domain;

import static org.assertj.core.api.Assertions.*;

import com.imhear.backend.domain.documents.exception.DocumentFailure;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

class DocumentFailureReasonTests {
    record InvalidRequest(String reason, String field, Runnable request) {}

    @TestFactory
    Stream<DynamicTest> requestFailuresHavePreciseReasonsWithoutChangingPublicCodes() {
        String cursor =
                DocumentCursor.encode(DocumentQuery.Kind.NEWS, "005930", "2026-12-14T00:00:00Z", "a".repeat(64));
        return List.of(
                        new InvalidRequest(
                                "INVALID_SYMBOL",
                                "symbol",
                                () -> DocumentQuery.parse(DocumentQuery.Kind.NEWS, "bad", 20, null)),
                        new InvalidRequest(
                                "PAGE_SIZE_OUT_OF_RANGE",
                                "limit",
                                () -> DocumentQuery.parse(DocumentQuery.Kind.NEWS, "005930", 101, null)),
                        new InvalidRequest("COMPANY_QUERY_EMPTY", "query", () -> CompanyQuery.parse("  ", 10)),
                        new InvalidRequest("COMPANY_QUERY_EMPTY", "query", () -> CompanyQuery.parse(null, 10)),
                        new InvalidRequest(
                                "COMPANY_QUERY_TOO_LONG", "query", () -> CompanyQuery.parse("가".repeat(101), 10)),
                        new InvalidRequest(
                                "COMPANY_QUERY_INVALID_CHARACTERS",
                                "query",
                                () -> CompanyQuery.parse("삼성\u0000전자", 10)),
                        new InvalidRequest(
                                "CURSOR_MALFORMED",
                                "cursor",
                                () -> DocumentQuery.parse(DocumentQuery.Kind.NEWS, "005930", 20, "!")),
                        new InvalidRequest(
                                "CURSOR_CONTEXT_MISMATCH",
                                "cursor",
                                () -> DocumentQuery.parse(DocumentQuery.Kind.NEWS, "000660", 20, cursor)),
                        new InvalidRequest(
                                "CURSOR_CONTEXT_MISMATCH",
                                "cursor",
                                () -> DocumentQuery.parse(DocumentQuery.Kind.DISCLOSURES, "005930", 20, cursor)))
                .stream()
                .map(test -> DynamicTest.dynamicTest(test.reason(), () -> assertThatThrownBy(test.request()::run)
                        .isInstanceOfSatisfying(DocumentFailure.class, error -> {
                            assertThat(error.reason().name()).isEqualTo(test.reason());
                            assertThat(error.field()).isEqualTo(test.field());
                            assertThat(error.code()).isEqualTo("INVALID_DOCUMENT_QUERY");
                            assertThat(error.getMessage()).doesNotContain("삼성", cursor);
                        })));
    }

    @Test
    void factoriesRejectMixingInputAndStoredDataReasons() {
        assertThatThrownBy(() -> DocumentFailure.invalid(DocumentFailure.Reason.NEWS_ORIGINAL_URL_INVALID))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DocumentFailure.invalidData(DocumentFailure.Reason.INVALID_SYMBOL, null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
