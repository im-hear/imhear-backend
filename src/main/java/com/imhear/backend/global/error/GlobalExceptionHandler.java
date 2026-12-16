package com.imhear.backend.global.error;

import java.util.List;
import java.util.Map;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** 도메인별 오류 처리 뒤에 적용하는 기본 HTTP 실패 경계. */
@RestControllerAdvice
@Order(Ordered.LOWEST_PRECEDENCE)
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {
    private final Map<String, ApiProblemType> problems;

    public GlobalExceptionHandler(List<ApiProblemCatalog> catalogs) {
        this.problems = ApiProblemCatalog.index(catalogs);
    }

    @ExceptionHandler(BusinessException.class)
    public final ResponseEntity<Object> business(BusinessException error, ServletWebRequest request) {
        ApiProblemType problem = problems.get(error.code());
        return problem == null ? unexpected(error, request) : ApiProblems.response(problem, error, request);
    }

    @ExceptionHandler(DataAccessException.class)
    public final ResponseEntity<Object> database(DataAccessException error, ServletWebRequest request) {
        ApiErrorCode code =
                DatabaseFailures.isTemporary(error) ? ApiErrorCode.DEPENDENCY_UNAVAILABLE : ApiErrorCode.INTERNAL_ERROR;
        return ApiProblems.response(code, code.status(), HttpHeaders.EMPTY, error, request);
    }

    @ExceptionHandler(Exception.class)
    public final ResponseEntity<Object> unexpected(Exception error, ServletWebRequest request) {
        return ApiProblems.response(
                ApiErrorCode.INTERNAL_ERROR, HttpStatus.INTERNAL_SERVER_ERROR, HttpHeaders.EMPTY, error, request);
    }

    @Override
    protected final ResponseEntity<Object> handleExceptionInternal(
            Exception error, Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        var servlet = (ServletWebRequest) request;
        if (servlet.getResponse() != null && servlet.getResponse().isCommitted()) return null;
        if (status.value() == 400) return invalidRequest(error, headers, servlet);
        return ApiProblems.response(ApiErrorCode.forMvcStatus(status), status, headers, error, servlet);
    }

    /** 도메인별 필드 오류만 확장하고 MVC 5xx 분류는 중앙에서 유지한다. */
    protected ResponseEntity<Object> invalidRequest(Exception error, HttpHeaders headers, ServletWebRequest request) {
        var response =
                ApiProblems.response(ApiErrorCode.INVALID_REQUEST, HttpStatus.BAD_REQUEST, headers, error, request);
        if (response != null && response.getBody() instanceof ProblemDetail body) {
            var fields = InputFailures.from(error);
            if (!fields.isEmpty()) {
                body.setProperty("fieldErrors", fields);
            }
        }
        return response;
    }
}
