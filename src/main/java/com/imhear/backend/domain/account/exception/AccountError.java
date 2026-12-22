package com.imhear.backend.domain.account.exception;

import com.imhear.backend.global.error.BusinessErrorCode;

public enum AccountError implements BusinessErrorCode {
    NOT_FOUND,
    DISABLED,
    PROVIDER_UNAVAILABLE,
    INVALID_RESPONSE,
    PRICE_OUT_OF_RANGE,
    INVALID_ORDER,
    CAPACITY_EXCEEDED,
    EXPIRED,
    ACCOUNT_MISMATCH;

    @Override
    public String code() {
        if (this == PRICE_OUT_OF_RANGE) return "ORDER_PRICE_OUT_OF_RANGE";
        return this == ACCOUNT_MISMATCH ? "PAPER_ACCOUNT_MISMATCH" : "PAPER_ACCOUNT_" + name();
    }
}
