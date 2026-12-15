package com.imhear.backend.global.error;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

/** 공개 오류 문구와 재시도 정책은 HTTP 경계에서 관리한다. */
public enum ApiErrorCode implements ApiProblemType {
    INVALID_REQUEST(HttpStatus.BAD_REQUEST, "요청 형식을 확인해 주세요."),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "요청을 처리하지 못했어요. 문제가 계속되면 문의해 주세요."),
    DEPENDENCY_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "서비스에 일시적으로 연결할 수 없어요. 잠시 후 다시 확인해 주세요.");

    private final HttpStatus status;
    private final String detail;

    ApiErrorCode(HttpStatus status, String detail) {
        this.status = status;
        this.detail = detail;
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

    /** 공통 오류는 작업의 멱등성이 확인되지 않아 자동 재시도를 허용하지 않는다. */
    public boolean retryable() {
        return false;
    }

    public static ApiErrorCode forMvcStatus(HttpStatusCode status) {
        return status.is5xxServerError() ? INTERNAL_ERROR : INVALID_REQUEST;
    }
}
