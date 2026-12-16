package com.imhear.backend.domain.documents.controller;

import com.imhear.backend.domain.documents.exception.DocumentFailure;
import com.imhear.backend.global.error.ApiProblemCatalog;
import com.imhear.backend.global.error.ApiProblems;
import com.imhear.backend.global.error.GlobalExceptionHandler;
import java.util.List;
import org.springframework.core.annotation.Order;
import org.springframework.http.*;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@Order(0)
@RestControllerAdvice(assignableTypes = DocumentController.class)
class DocumentErrors extends GlobalExceptionHandler {
    DocumentErrors(List<ApiProblemCatalog> catalogs) {
        super(catalogs);
    }

    @ExceptionHandler(DocumentFailure.class)
    ResponseEntity<Object> failure(DocumentFailure error, ServletWebRequest request) {
        return switch (error.reason()) {
            case INVALID_QUERY -> invalid(
                    error.field(),
                    "limit".equals(error.field()) ? "OUT_OF_RANGE" : "INVALID_VALUE",
                    error,
                    request,
                    HttpHeaders.EMPTY);
            case UNAVAILABLE -> ApiProblems.response(DocumentErrorCode.DOCUMENTS_UNAVAILABLE, error, request);
            case INVALID_DATA -> ApiProblems.response(DocumentErrorCode.DOCUMENT_DATA_INVALID, error, request);
            case INTERNAL -> unexpected(error, request);
        };
    }

    @Override
    protected ResponseEntity<Object> invalidRequest(Exception error, HttpHeaders headers, ServletWebRequest request) {
        String field = "request";
        String code = "INVALID_VALUE";
        if (error instanceof MissingServletRequestParameterException missing) {
            field = missing.getParameterName();
            code = "REQUIRED";
        } else if (error instanceof MethodArgumentTypeMismatchException mismatch) {
            field = mismatch.getName();
        }
        return invalid(field, code, error, request, headers);
    }

    private ResponseEntity<Object> invalid(
            String field, String code, Exception error, ServletWebRequest request, HttpHeaders headers) {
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
        var response = ApiProblems.response(DocumentErrorCode.INVALID_DOCUMENT_QUERY, headers, error, request);
        if (response != null)
            ((ProblemDetail) response.getBody())
                    .setProperty("fieldErrors", List.of(new DocumentProblem.FieldError(safeField, code, message)));
        return response;
    }
}
