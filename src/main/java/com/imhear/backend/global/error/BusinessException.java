package com.imhear.backend.global.error;

import java.util.Objects;
import java.util.regex.Pattern;

/** 예상 가능한 업무 거절. 공개 문구와 HTTP 상태는 API 카탈로그에서 결정한다. */
public class BusinessException extends RuntimeException {
    private static final Pattern CODE = Pattern.compile("[A-Z][A-Z0-9_]{0,99}");
    private final String code;

    public BusinessException(BusinessErrorCode reason) {
        this(reason, null);
    }

    public BusinessException(BusinessErrorCode reason, Throwable cause) {
        super("Business operation rejected", cause);
        this.code = checkedCode(Objects.requireNonNull(reason).code());
    }

    public final String code() {
        return code;
    }

    static String checkedCode(String value) {
        if (value == null || !CODE.matcher(value).matches()) {
            throw new IllegalArgumentException("Invalid business error code");
        }
        return value;
    }
}
