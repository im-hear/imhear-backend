package com.imhear.backend.global.error;

/** 서비스·업무 모델이 HTTP 타입 없이 표현하는 안정된 실패 식별자. */
@FunctionalInterface
public interface BusinessErrorCode {
    String code();
}
