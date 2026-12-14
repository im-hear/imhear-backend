package com.imhear.backend.documents.application;

import java.text.Normalizer;
import java.util.Locale;

public record CompanyQuery(String query, String term, int limit) {
    public static CompanyQuery parse(String query, int limit) {
        if (query == null || query.length() > 100) throw DocumentFailure.invalid("query");
        String display = Normalizer.normalize(query, Normalizer.Form.NFKC).strip();
        if (display.isEmpty() || display.length() > 100 || display.codePoints().anyMatch(Character::isISOControl))
            throw DocumentFailure.invalid("query");
        if (limit < 1 || limit > 100) throw DocumentFailure.invalid("limit");
        String term = display.replaceAll("[\\p{javaWhitespace}\\p{Zs}]+", "").toLowerCase(Locale.ROOT);
        if (term.startsWith("네이버")) term = "naver" + term.substring(3);
        else if (term.startsWith("엘지")) term = "lg" + term.substring(2);
        else if (term.startsWith("에스케이")) term = "sk" + term.substring(4);
        return new CompanyQuery(display, term, limit);
    }
}
