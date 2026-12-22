package com.imhear.backend.domain.agent.exception;

import com.imhear.backend.global.error.BusinessErrorCode;

public enum AnalysisError implements BusinessErrorCode {
    MARKET_AGENT_UNAVAILABLE,
    AGENT_TIMEOUT,
    AGENT_INVALID_RESPONSE;

    public String code() {
        return name();
    }
}
