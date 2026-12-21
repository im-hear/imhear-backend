package com.imhear.backend.domain.market.exception;

/** 기존 시세 API와 SSE가 공유하는 실패 사유. */
public final class MarketFailure extends RuntimeException {
    public enum Reason {
        INVALID_MARKET_QUERY,
        QUOTE_NOT_FOUND,
        MARKET_UNAVAILABLE
    }

    private final Reason reason;

    private MarketFailure(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }

    public String code() {
        return reason.name();
    }

    public static MarketFailure quoteNotFound() {
        return new MarketFailure(Reason.QUOTE_NOT_FOUND, "아직 수신한 시세가 없어요.");
    }

    public static MarketFailure unavailable() {
        return new MarketFailure(Reason.MARKET_UNAVAILABLE, "시세 저장소를 확인할 수 없어요. 잠시 후 다시 확인해주세요.");
    }

    public static MarketFailure unavailable(Throwable cause) {
        MarketFailure error = unavailable();
        error.initCause(cause);
        return error;
    }

    public static MarketFailure invalid() {
        return new MarketFailure(Reason.INVALID_MARKET_QUERY, "종목 코드와 조회 기간·분봉 간격을 확인해주세요.");
    }
}
