package com.imhear.backend.domain.order.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;

/** 수정·승인·주문 권한이 없는 불변 미리보기. 조건이 바뀌면 별도 초안으로 생성한다. */
public record OrderDraft(
        String draftId,
        String accountId,
        String symbol,
        String side,
        String orderType,
        String limitPrice,
        String quantity,
        String referencePrice,
        String estimatedAmount,
        Instant createdAt,
        Instant expiresAt) {
    @JsonProperty("version")
    public int version() {
        return 1;
    }

    @JsonProperty("status")
    public String status() {
        return "DRAFT";
    }
}
