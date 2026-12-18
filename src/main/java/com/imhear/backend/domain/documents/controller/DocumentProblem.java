package com.imhear.backend.domain.documents.controller;

import java.net.URI;
import java.util.List;

/** OpenAPI representation of the ProblemDetail extensions returned by this API. */
public record DocumentProblem(
        URI type,
        String title,
        int status,
        String detail,
        URI instance,
        String code,
        String traceId,
        boolean retryable,
        List<FieldError> fieldErrors) {
    public record FieldError(String field, String code, String message) {}
}
