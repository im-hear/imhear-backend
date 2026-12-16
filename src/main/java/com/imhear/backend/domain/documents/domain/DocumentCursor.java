package com.imhear.backend.domain.documents.domain;

import com.imhear.backend.domain.documents.exception.DocumentFailure;
import com.imhear.backend.domain.documents.exception.DocumentFailure.Reason;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Base64;

public record DocumentCursor(String sortValue, String id) {
    private static final Instant MIN = Instant.parse("0001-01-01T00:00:00Z");
    private static final Instant MAX = Instant.parse("9999-12-31T23:59:59.999999Z");

    public static String encode(DocumentQuery.Kind kind, String symbol, String sortValue, String id) {
        String raw = "1|" + kind.name() + "|" + symbol + "|" + sortValue + "|" + id;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    static DocumentCursor decode(DocumentQuery.Kind kind, String symbol, String token) {
        if (token.isEmpty() || token.length() > 512 || !token.matches("[A-Za-z0-9_-]+")) {
            throw DocumentFailure.invalid(Reason.CURSOR_MALFORMED);
        }
        try {
            String raw = new String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8);
            if (!Base64.getUrlEncoder()
                    .withoutPadding()
                    .encodeToString(raw.getBytes(StandardCharsets.UTF_8))
                    .equals(token)) {
                throw DocumentFailure.invalid(Reason.CURSOR_MALFORMED);
            }
            String[] fields = raw.split("\\|", -1);
            if (fields.length != 5 || !fields[0].equals("1")) {
                throw DocumentFailure.invalid(Reason.CURSOR_MALFORMED);
            }
            if (!fields[1].equals(kind.name()) || !fields[2].equals(symbol)) {
                throw DocumentFailure.invalid(Reason.CURSOR_CONTEXT_MISMATCH);
            }
            if (kind == DocumentQuery.Kind.NEWS) {
                Instant instant = Instant.parse(fields[3]);
                if (instant.isBefore(MIN)
                        || instant.isAfter(MAX)
                        || !instant.toString().equals(fields[3])
                        || !fields[4].matches("[0-9a-f]{64}")) {
                    throw DocumentFailure.invalid(Reason.CURSOR_MALFORMED);
                }
            } else {
                LocalDate date = LocalDate.parse(fields[3]);
                if (date.getYear() < 1
                        || date.getYear() > 9999
                        || !date.toString().equals(fields[3])
                        || !fields[4].matches("[0-9]{14}")) {
                    throw DocumentFailure.invalid(Reason.CURSOR_MALFORMED);
                }
            }
            return new DocumentCursor(fields[3], fields[4]);
        } catch (IllegalArgumentException | java.time.DateTimeException error) {
            throw DocumentFailure.invalid(Reason.CURSOR_MALFORMED);
        }
    }
}
