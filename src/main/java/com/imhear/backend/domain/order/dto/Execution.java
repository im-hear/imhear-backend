package com.imhear.backend.domain.order.dto;

import java.time.Instant;

public record Execution(String draftId, String status, String orderNumber, Instant updatedAt) {}
