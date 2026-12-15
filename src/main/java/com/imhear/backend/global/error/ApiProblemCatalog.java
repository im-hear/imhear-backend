package com.imhear.backend.global.error;

import java.util.*;
import org.springframework.http.HttpStatusCode;

/** 도메인의 controller/config에서 Bean으로 등록하는 공개 오류 매핑. */
public record ApiProblemCatalog(List<ApiProblemType> entries) {
    public ApiProblemCatalog {
        entries = List.copyOf(entries);
    }

    public static ApiProblemCatalog of(ApiProblemType... entries) {
        return new ApiProblemCatalog(List.of(entries));
    }

    static Map<String, ApiProblemType> index(List<ApiProblemCatalog> catalogs) {
        Map<String, ApiProblemType> result = new HashMap<>();
        for (ApiProblemType value : ApiErrorCode.values()) {
            register(result, value);
        }
        for (ApiProblemCatalog catalog : catalogs) {
            for (ApiProblemType value : catalog.entries()) {
                register(result, value);
            }
        }
        return Map.copyOf(result);
    }

    private static void register(Map<String, ApiProblemType> result, ApiProblemType value) {
        String code = BusinessException.checkedCode(value.code());
        HttpStatusCode status = Objects.requireNonNull(value.status());
        String detail = value.detail();
        if ((!status.is4xxClientError() && !status.is5xxServerError())
                || detail == null
                || detail.isBlank()
                || detail.length() > 1000) {
            throw new IllegalArgumentException("Invalid API error metadata");
        }
        // 등록 이후 공급 객체가 바뀌어도 응답 계약은 고정한다.
        var snapshot = new RegisteredProblem(code, HttpStatusCode.valueOf(status.value()), detail, value.retryable());
        if (result.putIfAbsent(code, snapshot) != null) {
            throw new IllegalArgumentException("Duplicate API error code: " + code);
        }
    }

    private record RegisteredProblem(String code, HttpStatusCode status, String detail, boolean retryable)
            implements ApiProblemType {}
}
