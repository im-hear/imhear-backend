package com.imhear.backend.domain.documents.controller;

import com.imhear.backend.global.error.ApiProblemType;
import org.springframework.http.HttpStatus;

public enum DocumentErrorCode implements ApiProblemType {
    INVALID_DOCUMENT_QUERY(HttpStatus.BAD_REQUEST, "검색어와 종목 코드, 페이지 크기, 커서를 확인해주세요.", false),
    DOCUMENTS_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "뉴스·공시 저장소를 조회할 수 없어요. 잠시 후 다시 확인해주세요.", true),
    DOCUMENT_DATA_INVALID(HttpStatus.SERVICE_UNAVAILABLE, "뉴스·공시 데이터 확인이 필요해요.", false);

    private final HttpStatus status;
    private final String detail;
    private final boolean retryable;

    DocumentErrorCode(HttpStatus status, String detail, boolean retryable) {
        this.status = status;
        this.detail = detail;
        this.retryable = retryable;
    }

    public String code() {
        return name();
    }

    public HttpStatus status() {
        return status;
    }

    public String detail() {
        return detail;
    }

    public boolean retryable() {
        return retryable;
    }
}
