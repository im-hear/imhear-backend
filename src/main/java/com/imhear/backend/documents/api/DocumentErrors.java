package com.imhear.backend.documents.api;

import com.imhear.backend.documents.application.DocumentFailure;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.*;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

@RestControllerAdvice(assignableTypes = DocumentController.class)
class DocumentErrors extends ResponseEntityExceptionHandler {
    private static final Logger LOG = LoggerFactory.getLogger(DocumentErrors.class);

    @ExceptionHandler(DocumentFailure.class)
    ResponseEntity<Object> failure(DocumentFailure error, HttpServletRequest request) {
        return switch (error.reason()) {
            case INVALID_QUERY -> invalid(
                    error.field(),
                    "limit".equals(error.field()) ? "OUT_OF_RANGE" : "INVALID_VALUE",
                    request,
                    new HttpHeaders());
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
        var response =
                problem(500, "INTERNAL_ERROR", "요청을 처리하지 못했어요. 잠시 후 다시 확인해주세요.", false, request, new HttpHeaders());
        var body = (ProblemDetail) response.getBody();
        // Class names aid diagnosis without logging exception messages containing SQL or provider data.
        LOG.error(
                "Unexpected document failure traceId={} exceptionType={}",
                body.getProperties().get("traceId"),
                error.getClass().getName());
        return response;
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception error, Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        var servlet = ((ServletWebRequest) request).getRequest();
        if (status.value() == 400) {
            String field = "request";
            String code = "INVALID_VALUE";
            if (error instanceof MissingServletRequestParameterException missing) {
                field = missing.getParameterName();
                code = "REQUIRED";
            } else if (error instanceof MethodArgumentTypeMismatchException mismatch) {
                field = mismatch.getName();
            }
            return invalid(field, code, servlet, headers);
        }
        return problem(status.value(), "INVALID_REQUEST", "요청 형식을 확인해주세요.", false, servlet, headers);
    }

    private ResponseEntity<Object> invalid(String field, String code, HttpServletRequest request, HttpHeaders headers) {
        String safeField =
                switch (field) {
                    case "symbol", "limit", "cursor", "query" -> field;
                    default -> "request";
                };
        String message =
                switch (safeField) {
                    case "symbol" -> "6자리 종목 코드를 입력해주세요.";
                    case "query" -> "회사명이나 종목 코드를 100자 이내로 입력해주세요.";
                    case "limit" -> "페이지 크기는 1부터 100까지 입력해주세요.";
                    case "cursor" -> "같은 종목·API의 이전 응답 커서를 사용해주세요.";
                    default -> "요청 형식을 확인해주세요.";
                };
        var response =
                problem(400, "INVALID_DOCUMENT_QUERY", "검색어와 종목 코드, 페이지 크기, 커서를 확인해주세요.", false, request, headers);
        ((ProblemDetail) response.getBody())
                .setProperty("fieldErrors", List.of(new DocumentProblem.FieldError(safeField, code, message)));
        return response;
    }

    ResponseEntity<Object> problem(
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
        if (status == 503) LOG.warn("Document request failed code={} traceId={}", code, traceId);
        return new ResponseEntity<>(problem, headers, HttpStatusCode.valueOf(status));
    }
}
