package com.imhear.backend.domain.documents.domain;

import static org.junit.jupiter.api.Assertions.*;

import com.imhear.backend.domain.documents.exception.DocumentFailure;
import org.junit.jupiter.api.Test;

class CompanyQueryTests {
    @Test
    void normalizesDisplaySeparatelyFromSearchTermsAndAliases() {
        var query = CompanyQuery.parse("  ＳＫ 하이닉스  ", 10);
        assertEquals("SK 하이닉스", query.query());
        assertEquals("sk하이닉스", query.term());
        assertEquals("네이버", CompanyQuery.parse("네이버", 10).term());
        assertEquals("naver", CompanyQuery.parse("네이버", 10).alias());
        assertEquals("lg전자", CompanyQuery.parse("엘지 전자", 10).alias());
        assertEquals("sk", CompanyQuery.parse("에스케이", 10).alias());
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
