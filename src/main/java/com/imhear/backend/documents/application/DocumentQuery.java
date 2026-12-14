package com.imhear.backend.documents.application;

public record DocumentQuery(Kind kind, String symbol, int limit, DocumentCursor cursor) {
    public enum Kind {
        NEWS,
        DISCLOSURES
    }

    public static DocumentQuery parse(Kind kind, String symbol, int limit, String token) {
        if (symbol == null || !symbol.matches("[0-9A-Z]{6}") || limit < 1 || limit > 100) {
            throw DocumentFailure.invalid();
        }
        return new DocumentQuery(
                kind, symbol, limit, token == null ? null : DocumentCursor.decode(kind, symbol, token));
    }
}
