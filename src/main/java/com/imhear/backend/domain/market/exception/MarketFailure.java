package com.imhear.backend.domain.market.exception;

public final class MarketFailure extends RuntimeException {
    private final int status;
    private final String code;

    public MarketFailure(int status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public int status() {
        return status;
    }

    public String code() {
        return code;
    }

    public static MarketFailure unavailable() {
        return new MarketFailure(503, "MARKET_UNAVAILABLE", "시세 저장소를 확인할 수 없어요. 잠시 후 다시 확인해주세요.");
    }

    public static MarketFailure unavailable(Throwable cause) {
        MarketFailure error = unavailable();
        error.initCause(cause);
        return error;
    }

    public static MarketFailure invalid() {
        return new MarketFailure(400, "INVALID_MARKET_QUERY", "종목 코드와 조회 기간·분봉 간격을 확인해주세요.");
    }
}
