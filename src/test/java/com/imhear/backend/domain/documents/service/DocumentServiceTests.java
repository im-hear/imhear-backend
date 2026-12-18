package com.imhear.backend.domain.documents.service;

import static org.junit.jupiter.api.Assertions.*;

import com.imhear.backend.domain.documents.domain.CompanyQuery;
import com.imhear.backend.domain.documents.domain.DocumentQuery;
import com.imhear.backend.domain.documents.dto.DocumentData;
import com.imhear.backend.domain.documents.exception.DocumentFailure;
import com.imhear.backend.domain.documents.repository.DocumentRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class DocumentServiceTests {
    private final Stub store = new Stub();
    private final DocumentService service = new DocumentService(store);

    @Test
    void usesTheLastReturnedItemForTheNextCursor() {
        store.news = List.of(news("a"), news("b"), news("c"));
        var page = service.news("005930", 2, null);
        assertEquals(2, page.items().size());
        assertTrue(page.hasNext());
        var cursor = DocumentQuery.parse(DocumentQuery.Kind.NEWS, "005930", 2, page.nextCursor())
                .cursor();
        assertEquals("b".repeat(64), cursor.id());
        assertEquals(2, store.last.limit());
    }

    @Test
    void emptyAndLastPagesHaveNoNextCursor() {
        assertFalse(service.news("005930", 20, null).hasNext());
        assertNull(service.news("005930", 20, null).nextCursor());
        store.disclosures = List.of(disclosure("20261214000003"), disclosure("20261214000002"));
        var page = service.disclosures("005930", 1, null);
        var cursor = DocumentQuery.parse(DocumentQuery.Kind.DISCLOSURES, "005930", 1, page.nextCursor())
                .cursor();
        assertEquals("20261214000003", cursor.id());
        assertEquals("2026-12-14", cursor.sortValue());
    }

    @Test
    void validationPrecedesTheStoreCall() {
        assertThrows(DocumentFailure.class, () -> service.news("invalid", 20, null));
        assertNull(store.last);
    }

    private static DocumentData.News news(String value) {
        var now = Instant.parse("2026-12-14T00:00:00Z");
        return new DocumentData.News(
                "naver-news:" + value.repeat(64),
                "005930",
                "Company",
                "Title",
                now,
                now,
                "naver-api-hub",
                "https://example.test/news",
                "https://example.test/provider",
                1,
                value.repeat(64),
                "passage",
                "provider-search-snippet",
                "query",
                now,
                value.repeat(64));
    }

    private static DocumentData.Disclosure disclosure(String receipt) {
        return new DocumentData.Disclosure(
                "dart:" + receipt,
                receipt,
                "005930",
                "00126380",
                "Company",
                "Title",
                LocalDate.parse("2026-12-14"),
                Instant.parse("2026-12-14T01:00:00Z"),
                "opendart",
                "https://dart.fss.or.kr/dsaf001/main.do?rcpNo=" + receipt,
                1);
    }

    private static class Stub implements DocumentRepository {
        List<DocumentData.News> news = List.of();
        List<DocumentData.Disclosure> disclosures = List.of();
        DocumentQuery last;

        public List<DocumentData.Company> companies(CompanyQuery query) {
            return List.of();
        }

        public List<DocumentData.News> news(DocumentQuery query) {
            last = query;
            return news;
        }

        public List<DocumentData.Disclosure> disclosures(DocumentQuery query) {
            last = query;
            return disclosures;
        }
    }
}
