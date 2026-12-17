package com.imhear.backend.domain.documents.domain;

import com.imhear.backend.domain.documents.exception.DocumentFailure;
import com.imhear.backend.domain.documents.exception.DocumentFailure.Reason;

public record DocumentQuery(Kind kind, String symbol, int limit, DocumentCursor cursor) {
    public enum Kind {
        NEWS,
        DISCLOSURES
    }

    public static DocumentQuery parse(Kind kind, String symbol, int limit, String token) {
        if (symbol == null || !symbol.matches("[0-9A-Z]{6}")) {
            throw DocumentFailure.invalid(Reason.INVALID_SYMBOL);
        }
        if (limit < 1 || limit > 100) {
            throw DocumentFailure.invalid(Reason.PAGE_SIZE_OUT_OF_RANGE);
        }
        return new DocumentQuery(
                kind, symbol, limit, token == null ? null : DocumentCursor.decode(kind, symbol, token));
    }
}
