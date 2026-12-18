package com.imhear.backend.domain.documents.domain;

import static org.junit.jupiter.api.Assertions.*;

import com.imhear.backend.domain.documents.exception.DocumentFailure;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Test;

class DocumentQueryTests {
    private static final String ID = "a".repeat(64);

    @Test
    void cursorRoundTripPreservesTheSortKeyAndContext() {
        var token = DocumentCursor.encode(DocumentQuery.Kind.NEWS, "005930", "2026-12-14T01:02:03.123456Z", ID);
        var query = DocumentQuery.parse(DocumentQuery.Kind.NEWS, "005930", 20, token);
        assertEquals("2026-12-14T01:02:03.123456Z", query.cursor().sortValue());
        assertEquals(ID, query.cursor().id());
        assertNull(DocumentQuery.parse(DocumentQuery.Kind.DISCLOSURES, "005930", 100, null)
                .cursor());
    }

    @Test
    void invalidRequestsAreRejectedBeforeStorage() {
        for (String symbol : new String[] {"", "5930", "0059300", "00593'", "00593a"}) {
            assertThrows(DocumentFailure.class, () -> DocumentQuery.parse(DocumentQuery.Kind.NEWS, symbol, 20, null));
        }
        for (int limit : new int[] {0, -1, 101}) {
            assertThrows(
                    DocumentFailure.class, () -> DocumentQuery.parse(DocumentQuery.Kind.NEWS, "005930", limit, null));
        }
        assertNotNull(DocumentQuery.parse(DocumentQuery.Kind.NEWS, "00000A", 1, null));
    }

    @Test
    void malformedAndCrossContextCursorsAreRejected() {
        var valid = DocumentCursor.encode(DocumentQuery.Kind.NEWS, "005930", "2026-12-14T00:00:00Z", ID);
        assertThrows(DocumentFailure.class, () -> DocumentQuery.parse(DocumentQuery.Kind.NEWS, "000660", 20, valid));
        assertThrows(
                DocumentFailure.class, () -> DocumentQuery.parse(DocumentQuery.Kind.DISCLOSURES, "005930", 20, valid));
        for (String token : new String[] {
            "",
            "!",
            "x".repeat(513),
            encode("2|NEWS|005930|2026-12-14T00:00:00Z|" + ID),
            encode("1|NEWS|005930|+999999999-12-31T00:00:00Z|" + ID),
            encode("1|NEWS|005930|2026-12-14T00:00:00Z|not-an-id")
        }) {
            assertThrows(
                    DocumentFailure.class, () -> DocumentQuery.parse(DocumentQuery.Kind.NEWS, "005930", 20, token));
        }
        var disclosure =
                DocumentCursor.encode(DocumentQuery.Kind.DISCLOSURES, "005930", "2026-12-14", "20261214000001");
        assertEquals(
                "2026-12-14",
                DocumentQuery.parse(DocumentQuery.Kind.DISCLOSURES, "005930", 20, disclosure)
                        .cursor()
                        .sortValue());
    }

    private String encode(String value) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }
}
