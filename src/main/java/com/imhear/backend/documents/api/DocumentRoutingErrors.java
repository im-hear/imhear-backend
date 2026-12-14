package com.imhear.backend.documents.api;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponse;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Routing failures can occur before Spring selects a controller for scoped advice. */
@RestControllerAdvice
class DocumentRoutingErrors {
    private final DocumentErrors errors;

    DocumentRoutingErrors(DocumentErrors errors) {
        this.errors = errors;
    }

    @ExceptionHandler({HttpRequestMethodNotSupportedException.class, HttpMediaTypeNotAcceptableException.class})
    ResponseEntity<Object> routing(Exception error, HttpServletRequest request) throws Exception {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if (!path.equals("/api/v1/news") && !path.equals("/api/v1/disclosures") && !path.equals("/api/v1/companies")) {
            throw error;
        }
        var response = (ErrorResponse) error;
        return errors.problem(
                response.getStatusCode().value(),
                "INVALID_REQUEST",
                "요청 형식을 확인해주세요.",
                false,
                request,
                response.getHeaders());
    }
}
