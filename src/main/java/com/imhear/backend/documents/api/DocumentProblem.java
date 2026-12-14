package com.imhear.backend.documents.api;

import java.net.URI;

/** OpenAPI representation of the ProblemDetail extensions returned by this API. */
public record DocumentProblem(
        URI type,
        String title,
        int status,
        String detail,
        URI instance,
        String code,
        String traceId,
        boolean retryable) {}
