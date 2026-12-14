package com.imhear.backend.global.error;

import org.springframework.http.HttpStatusCode;

/** 도메인별 API 카탈로그가 정의하는 공개 오류 계약. 업무 예외 자체는 HTTP에 의존하지 않는다. */
public interface ApiProblemType {
    String code();

    HttpStatusCode status();

    String detail();

    boolean retryable();
}
