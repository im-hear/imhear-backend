package com.imhear.backend.documents.application;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class CompanyQueryTests {
    @Test
    void normalizesDisplaySeparatelyFromSearchTermsAndAliases() {
        var query = CompanyQuery.parse("  ＳＫ 하이닉스  ", 10);
        assertEquals("SK 하이닉스", query.query());
        assertEquals("sk하이닉스", query.term());
        assertEquals("naver", CompanyQuery.parse("네이버", 10).term());
        assertEquals("lg전자", CompanyQuery.parse("엘지 전자", 10).term());
        assertEquals("sk", CompanyQuery.parse("에스케이", 10).term());
    }

    @Test
    void validatesBeforeDatabaseAccess() {
        for (String q : new String[] {"", "  ", "a".repeat(101)}) {
            var error = assertThrows(DocumentFailure.class, () -> CompanyQuery.parse(q, 10));
            assertEquals("query", error.field());
        }
        assertThrows(DocumentFailure.class, () -> CompanyQuery.parse(null, 10));
        assertThrows(DocumentFailure.class, () -> CompanyQuery.parse("삼성", 0));
        assertThrows(DocumentFailure.class, () -> CompanyQuery.parse("삼성", 101));
    }
}
