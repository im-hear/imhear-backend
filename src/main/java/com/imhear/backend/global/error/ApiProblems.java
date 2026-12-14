package com.imhear.backend.global.error;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URI;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.*;
import org.springframework.web.context.request.ServletWebRequest;

/** 외부 예외의 message/body 대신 검토한 공개 카탈로그만 직렬화한다. */
public final class ApiProblems {
    private static final Logger LOG = LoggerFactory.getLogger(ApiProblems.class);

    private ApiProblems() {}

    public static ResponseEntity<Object> response(ApiProblemType code, Exception error, ServletWebRequest request) {
        return response(code, code.status(), HttpHeaders.EMPTY, error, request);
    }

    public static ResponseEntity<Object> response(
            ApiProblemType code, HttpHeaders headers, Exception error, ServletWebRequest request) {
        return response(code, code.status(), headers, error, request);
    }

    static ResponseEntity<Object> response(
            ApiProblemType code,
            HttpStatusCode status,
            HttpHeaders original,
            Exception error,
            ServletWebRequest request) {
        HttpServletResponse response = request.getResponse();
        if (response != null && response.isCommitted()) return null;

        String traceId = UUID.randomUUID().toString();
        var body = ProblemDetail.forStatusAndDetail(status, code.detail());
        body.setInstance(URI.create(request.getRequest().getRequestURI()));
        body.setProperty("code", code.code());
        body.setProperty("traceId", traceId);
        // 공통 경계에서는 작업의 멱등성을 알 수 없으므로 자동 재시도를 허용하지 않는다.
        body.setProperty("retryable", code.retryable());
        var headers = new HttpHeaders();
        headers.putAll(original);
        headers.setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        headers.setCacheControl("no-store");
        headers.set("X-Trace-Id", traceId);
        if (status.value() == 500) {
            request.getRequest().setAttribute(RequestDispatcher.ERROR_EXCEPTION, error);
            LOG.error(
                    "api_failure code={} traceId={} exception={}",
                    code,
                    traceId,
                    error.getClass().getName());
        } else if (status.is5xxServerError()) {
            LOG.warn(
                    "api_failure code={} traceId={} exception={}",
                    code,
                    traceId,
                    error.getClass().getName());
        }
        return new ResponseEntity<>(body, headers, status);
    }
}
