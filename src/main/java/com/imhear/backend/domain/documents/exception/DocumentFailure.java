package com.imhear.backend.domain.documents.exception;

import com.imhear.backend.global.error.BusinessErrorCode;
import com.imhear.backend.global.error.BusinessException;

/** 세부 실패 사유와 공개 오류 분류를 분리해 소비자의 기존 복구 계약을 유지한다. */
public final class DocumentFailure extends BusinessException {
    public enum Reason implements BusinessErrorCode {
        INVALID_SYMBOL("INVALID_DOCUMENT_QUERY", "symbol"),
        COMPANY_QUERY_EMPTY("INVALID_DOCUMENT_QUERY", "query"),
        COMPANY_QUERY_TOO_LONG("INVALID_DOCUMENT_QUERY", "query"),
        COMPANY_QUERY_INVALID_CHARACTERS("INVALID_DOCUMENT_QUERY", "query"),
        PAGE_SIZE_OUT_OF_RANGE("INVALID_DOCUMENT_QUERY", "limit"),
        CURSOR_MALFORMED("INVALID_DOCUMENT_QUERY", "cursor"),
        CURSOR_CONTEXT_MISMATCH("INVALID_DOCUMENT_QUERY", "cursor"),
        REQUEST_INVALID("INVALID_DOCUMENT_QUERY", "request"),

        STORE_DISABLED("DOCUMENTS_UNAVAILABLE"),
        STORE_TEMPORARILY_UNAVAILABLE("DOCUMENTS_UNAVAILABLE"),
        STORE_QUERY_FAILED("INTERNAL_ERROR"),

        COMPANY_RECORD_INVALID("DOCUMENT_DATA_INVALID"),
        NEWS_DOCUMENT_ID_INVALID("DOCUMENT_DATA_INVALID"),
        NEWS_ORIGINAL_URL_INVALID("DOCUMENT_DATA_INVALID"),
        NEWS_PROVIDER_URL_INVALID("DOCUMENT_DATA_INVALID"),
        NEWS_CONTENT_HASH_INVALID("DOCUMENT_DATA_INVALID"),
        NEWS_SUMMARY_HASH_INVALID("DOCUMENT_DATA_INVALID"),
        NEWS_SUMMARY_TYPE_INVALID("DOCUMENT_DATA_INVALID"),
        NEWS_SUMMARY_TOO_LONG("DOCUMENT_DATA_INVALID"),
        NEWS_RECORD_INVALID("DOCUMENT_DATA_INVALID"),
        DISCLOSURE_RECEIPT_NO_INVALID("DOCUMENT_DATA_INVALID"),
        DISCLOSURE_CORP_CODE_INVALID("DOCUMENT_DATA_INVALID"),
        DISCLOSURE_DATE_INVALID("DOCUMENT_DATA_INVALID"),
        DISCLOSURE_RECORD_INVALID("DOCUMENT_DATA_INVALID"),
        DOCUMENT_TITLE_INVALID("DOCUMENT_DATA_INVALID"),
        DOCUMENT_TIMESTAMP_INVALID("DOCUMENT_DATA_INVALID"),
        DOCUMENT_REVISION_INVALID("DOCUMENT_DATA_INVALID");

        private final String code;
        private final String field;

        Reason(String code) {
            this(code, null);
        }

        Reason(String code, String field) {
            this.code = code;
            this.field = field;
        }

        @Override
        public String code() {
            return code;
        }

        public boolean isInvalidQuery() {
            return "INVALID_DOCUMENT_QUERY".equals(code);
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
        Reason reason =
                switch (field == null ? "" : field) {
                    case "symbol" -> Reason.INVALID_SYMBOL;
                    case "query" -> Reason.REQUEST_INVALID;
                    case "limit" -> Reason.PAGE_SIZE_OUT_OF_RANGE;
                    case "cursor" -> Reason.CURSOR_MALFORMED;
                    default -> Reason.REQUEST_INVALID;
                };
        return new DocumentFailure(reason, null, field);
    }

    public static DocumentFailure invalid(Reason reason) {
        if (!reason.isInvalidQuery()) {
            throw new IllegalArgumentException("Input failure reason required");
        }
        return new DocumentFailure(reason, null, reason.field);
    }

    public static DocumentFailure disabled() {
        return new DocumentFailure(Reason.STORE_DISABLED, null, null);
    }

    public static DocumentFailure unavailable(Throwable cause) {
        return new DocumentFailure(Reason.STORE_TEMPORARILY_UNAVAILABLE, cause, null);
    }

    public static DocumentFailure invalidData(Reason reason, Throwable cause) {
        if (!"DOCUMENT_DATA_INVALID".equals(reason.code())) {
            throw new IllegalArgumentException("Stored data failure reason required");
        }
        return new DocumentFailure(reason, cause, null);
    }

    public static DocumentFailure queryFailed(Throwable cause) {
        return new DocumentFailure(Reason.STORE_QUERY_FAILED, cause, null);
    }
}
