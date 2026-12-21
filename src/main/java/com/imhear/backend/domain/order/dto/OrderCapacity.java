package com.imhear.backend.domain.order.dto;

import java.time.Instant;

/** 매수는 현금 한도, 매도는 매매 가능 수량의 기준가 환산 금액이다. */
public record OrderCapacity(
        String accountId,
        String symbol,
        String side,
        String orderType,
        String limitPrice,
        String referencePrice,
        String availableAmount,
        String availableQuantity,
        Instant fetchedAt) {}
