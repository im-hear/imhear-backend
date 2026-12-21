package com.imhear.backend.domain.order.exception;

import com.imhear.backend.global.error.BusinessErrorCode;

public enum OrderError implements BusinessErrorCode {
    INVALID_INPUT,
    DRAFT_NOT_FOUND,
    IDEMPOTENCY_CONFLICT,
    DRAFT_EXPIRED,
    CAPACITY_EXCEEDED,
    EXECUTION_NOT_FOUND,
    EXECUTION_DISABLED,
    ALREADY_CLAIMED,
    ACCOUNT_BUSY,
    PREFLIGHT_UNAVAILABLE,
    DRAFT_STORAGE_INCONSISTENT,
    RESULT_UNCONFIRMED,
    STORE_UNAVAILABLE;

    @Override
    public String code() {
        return "ORDER_" + name();
    }
}
