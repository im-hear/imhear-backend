package com.imhear.backend.domain.documents.exception;

import com.imhear.backend.global.error.BusinessErrorCode;
import com.imhear.backend.global.error.BusinessException;

public final class DocumentFailure extends BusinessException {
    public enum Reason implements BusinessErrorCode {
        INVALID_QUERY("INVALID_DOCUMENT_QUERY"),
        UNAVAILABLE("DOCUMENTS_UNAVAILABLE"),
        INTERNAL("INTERNAL_ERROR"),
        INVALID_DATA("DOCUMENT_DATA_INVALID");

        private final String code;

        Reason(String code) {
            this.code = code;
        }

        @Override
        public String code() {
            return code;
        }
    }

    private final Reason reason;
    private final String field;

    private DocumentFailure(Reason reason, Throwable cause, String field) {
        super(reason, cause);
        this.reason = reason;
        this.field = field;
    }

    public Reason reason() {
        return reason;
    }

    public String field() {
        return field;
    }

    public static DocumentFailure invalid(String field) {
        return new DocumentFailure(Reason.INVALID_QUERY, null, field);
    }

    public static DocumentFailure unavailable(Throwable cause) {
        return new DocumentFailure(Reason.UNAVAILABLE, cause, null);
    }

    public static DocumentFailure invalidData(Throwable cause) {
        return new DocumentFailure(Reason.INVALID_DATA, cause, null);
    }

    public static DocumentFailure internal(Throwable cause) {
        return new DocumentFailure(Reason.INTERNAL, cause, null);
    }
}
