package com.imhear.backend.domain.market.exception;

import com.imhear.backend.global.error.BusinessErrorCode;

public enum ChartError implements BusinessErrorCode {
    CHART_RANGE_INVALID,
    CHART_SOURCE_DISABLED,
    CHART_DATA_INVALID;

    public String code() {
        return name();
    }
}
