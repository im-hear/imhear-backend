package com.imhear.backend.domain.order.dto;

import java.time.Instant;

public record Execution(
        String draftId,
        String status,
        String orderNumber,
        Instant updatedAt,
        @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                String failureCode) {
    public Execution(String draftId, String status, String orderNumber, Instant updatedAt) {
        this(draftId, status, orderNumber, updatedAt, null);
    }

    @Override
    public String toString() {
        return "Execution[status=" + status + "]";
    }
}
