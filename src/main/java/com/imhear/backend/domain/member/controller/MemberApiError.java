package com.imhear.backend.domain.member.controller;

import com.imhear.backend.global.error.ApiProblemType;
import org.springframework.http.HttpStatus;

public enum MemberApiError implements ApiProblemType {
    ACCESS_TOKEN_INVALID(HttpStatus.UNAUTHORIZED, "로그인 정보를 새로 확인해 주세요."),
    REFRESH_TOKEN_INVALID(HttpStatus.UNAUTHORIZED, "로그인 유지 시간이 만료되었어요. 다시 로그인해 주세요."),
    REFRESH_TOKEN_REUSED(HttpStatus.UNAUTHORIZED, "로그인 정보가 다시 사용되어 연결을 종료했어요. 다시 로그인해 주세요."),
    AUTH_SESSION_LIMIT(HttpStatus.TOO_MANY_REQUESTS, "로그인 중인 기기가 많아요. 기존 연결을 종료한 뒤 다시 시도해 주세요."),
    MEMBER_INPUT_INVALID(HttpStatus.BAD_REQUEST, "회원 정보를 확인해 주세요."),
    AUTH_REQUEST_TOO_LARGE(HttpStatus.CONTENT_TOO_LARGE, "요청 크기를 줄여 다시 시도해 주세요."),
    AUTHENTICATION_REQUIRED(HttpStatus.UNAUTHORIZED, "로그인 후 이용해 주세요."),
    AUTHENTICATION_FAILED(HttpStatus.UNAUTHORIZED, "이메일과 비밀번호를 확인해 주세요."),
    ACCESS_DENIED(HttpStatus.FORBIDDEN, "이 작업을 수행할 권한이 없어요."),
    CSRF_REJECTED(HttpStatus.FORBIDDEN, "보안 정보를 새로 확인한 후 다시 시도해 주세요."),
    EMAIL_VERIFICATION_INVALID(HttpStatus.BAD_REQUEST, "인증 정보가 만료되었거나 사용할 수 없어요. 인증 메일을 다시 요청해 주세요."),
    MEMBER_NOT_ACTIVE(HttpStatus.UNAUTHORIZED, "로그인 후 이용해 주세요."),
    AUTH_RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "요청이 많아요. 잠시 후 다시 시도해 주세요."),
    AUTH_SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "인증 서비스에 연결할 수 없어요. 잠시 후 다시 확인해 주세요."),
    AUTH_NOT_ENABLED(HttpStatus.SERVICE_UNAVAILABLE, "인증 서비스를 준비 중이에요.");
    private final HttpStatus status;
    private final String detail;

    MemberApiError(HttpStatus status, String detail) {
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

    public boolean retryable() {
        return false;
    }
}
