package com.imhear.backend.domain.member.exception;

import com.imhear.backend.global.error.BusinessErrorCode;

public enum MemberError implements BusinessErrorCode {
    ACCESS_TOKEN_INVALID,
    REFRESH_TOKEN_INVALID,
    REFRESH_TOKEN_REUSED,
    AUTH_SESSION_LIMIT,
    MEMBER_INPUT_INVALID,
    AUTHENTICATION_REQUIRED,
    AUTHENTICATION_FAILED,
    ACCESS_DENIED,
    CSRF_REJECTED,
    EMAIL_VERIFICATION_INVALID,
    MEMBER_NOT_ACTIVE,
    AUTH_RATE_LIMITED,
    AUTH_SERVICE_UNAVAILABLE,
    AUTH_NOT_ENABLED;

    @Override
    public String code() {
        return name();
    }
}
