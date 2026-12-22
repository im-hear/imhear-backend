package com.imhear.backend.domain.notification.controller;

import com.imhear.backend.domain.notification.service.NotificationError;
import com.imhear.backend.global.error.ApiProblemType;
import org.springframework.http.HttpStatus;

public enum Problem implements ApiProblemType {
    DEVICES(HttpStatus.CONFLICT, "등록 기기가 10개를 넘을 수 없어요."),
    PUSH_DISABLED(HttpStatus.SERVICE_UNAVAILABLE, "푸시 알림을 사용할 수 없어요."),
    INVALID(HttpStatus.BAD_REQUEST, "알림 설정을 확인해 주세요."),
    LIMIT(HttpStatus.CONFLICT, "목표가 알림은 최대 20개까지 등록할 수 있어요."),
    DUPLICATE(HttpStatus.CONFLICT, "이미 등록한 목표가 알림이에요.");
    private final HttpStatus status;
    private final String detail;

    Problem(HttpStatus status, String detail) {
        this.status = status;
        this.detail = detail;
    }

    public String code() {
        return NotificationError.valueOf(name()).code();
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
