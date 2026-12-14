package com.imhear.backend.documents.application;

public final class DocumentFailure extends RuntimeException {
    public enum Reason {
        INVALID_QUERY,
        UNAVAILABLE,
        INVALID_DATA
    }

    private final Reason reason;

    private DocumentFailure(Reason reason, Throwable cause) {
        super(reason.name(), cause);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }

    public static DocumentFailure invalid() {
        return new DocumentFailure(Reason.INVALID_QUERY, null);
    }

    public static DocumentFailure unavailable(Throwable cause) {
        return new DocumentFailure(Reason.UNAVAILABLE, cause);
    }

    public static DocumentFailure invalidData(Throwable cause) {
        return new DocumentFailure(Reason.INVALID_DATA, cause);
    }
}
