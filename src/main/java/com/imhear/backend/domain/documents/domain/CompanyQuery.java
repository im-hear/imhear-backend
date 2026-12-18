package com.imhear.backend.domain.documents.domain;

import com.imhear.backend.domain.documents.exception.DocumentFailure;
import com.imhear.backend.domain.documents.exception.DocumentFailure.Reason;
import java.text.Normalizer;
import java.util.Locale;

public record CompanyQuery(String query, String term, String alias, int limit) {
    public static CompanyQuery parse(String query, int limit) {
        if (query == null || query.isBlank()) {
            throw DocumentFailure.invalid(Reason.COMPANY_QUERY_EMPTY);
        }
        if (query.length() > 100) {
            throw DocumentFailure.invalid(Reason.COMPANY_QUERY_TOO_LONG);
        }
        String display = Normalizer.normalize(query, Normalizer.Form.NFKC).strip();
        if (display.isEmpty()) {
            throw DocumentFailure.invalid(Reason.COMPANY_QUERY_EMPTY);
        }
        if (display.length() > 100) {
            throw DocumentFailure.invalid(Reason.COMPANY_QUERY_TOO_LONG);
        }
        if (display.codePoints().anyMatch(Character::isISOControl)) {
            throw DocumentFailure.invalid(Reason.COMPANY_QUERY_INVALID_CHARACTERS);
        }
        if (limit < 1 || limit > 100) {
            throw DocumentFailure.invalid(Reason.PAGE_SIZE_OUT_OF_RANGE);
        }
        String term = display.replaceAll("[\\p{javaWhitespace}\\p{Zs}]+", "").toLowerCase(Locale.ROOT);
        String alias = term;
        if (term.startsWith("네이버")) alias = "naver" + term.substring(3);
        else if (term.startsWith("naver")) alias = "네이버" + term.substring(5);
        else if (term.startsWith("엘지")) alias = "lg" + term.substring(2);
        else if (term.startsWith("lg")) alias = "엘지" + term.substring(2);
        else if (term.startsWith("에스케이")) alias = "sk" + term.substring(4);
        else if (term.startsWith("sk")) alias = "에스케이" + term.substring(2);
        return new CompanyQuery(display, term, alias, limit);
    }
}
