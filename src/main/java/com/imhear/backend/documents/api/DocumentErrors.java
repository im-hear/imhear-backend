package com.imhear.backend.documents.api;

import com.imhear.backend.documents.application.DocumentFailure;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

@RestControllerAdvice(assignableTypes = DocumentController.class)
class DocumentErrors extends ResponseEntityExceptionHandler {
    private static final Logger LOG = LoggerFactory.getLogger(DocumentErrors.class);

    @ExceptionHandler(DocumentFailure.class)
    ResponseEntity<Object> failure(DocumentFailure error, HttpServletRequest request) {
        return switch (error.reason()) {
            case INVALID_QUERY -> problem(
                    400, "INVALID_DOCUMENT_QUERY", "종목 코드와 페이지 크기, 커서를 확인해주세요.", false, request, new HttpHeaders());
            case UNAVAILABLE -> problem(
                    503,
                    "DOCUMENTS_UNAVAILABLE",
                    "뉴스·공시 저장소를 조회할 수 없어요. 잠시 후 다시 확인해주세요.",
                    true,
                    request,
                    new HttpHeaders());
            case INVALID_DATA -> problem(
                    503, "DOCUMENT_DATA_INVALID", "뉴스·공시 데이터 확인이 필요해요.", false, request, new HttpHeaders());
        };
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Object> unexpected(Exception error, HttpServletRequest request) {
        return problem(500, "INTERNAL_ERROR", "요청을 처리하지 못했어요. 잠시 후 다시 확인해주세요.", false, request, new HttpHeaders());
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception error, Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        boolean invalid = status.value() == 400;
        return problem(
                status.value(),
                invalid ? "INVALID_DOCUMENT_QUERY" : "INVALID_REQUEST",
                invalid ? "종목 코드와 페이지 크기, 커서를 확인해주세요." : "요청 형식을 확인해주세요.",
                false,
                ((ServletWebRequest) request).getRequest(),
                headers);
    }

    private ResponseEntity<Object> problem(
            int status,
            String code,
            String detail,
            boolean retryable,
            HttpServletRequest request,
            HttpHeaders original) {
        String traceId = UUID.randomUUID().toString();
        var problem = ProblemDetail.forStatusAndDetail(HttpStatusCode.valueOf(status), detail);
        problem.setInstance(URI.create(request.getRequestURI()));
        problem.setProperty("code", code);
        problem.setProperty("traceId", traceId);
        problem.setProperty("retryable", retryable);
        var headers = new HttpHeaders();
        headers.putAll(original);
        headers.setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        headers.setCacheControl("no-store");
        headers.set("X-Trace-Id", traceId);
        if (status >= 500) {
            // Do not log provider payloads, JDBC connection details or SQL parameters.
            LOG.warn("Document request failed code={} traceId={}", code, traceId);
        }
        return new ResponseEntity<>(problem, headers, HttpStatusCode.valueOf(status));
    }
}
