package com.imhear.backend.domain.market.stream;

public final class StreamFailure extends RuntimeException {
    private final String code;

    public StreamFailure(String code) {
        super(code);
        this.code = code;
    }

    public StreamFailure(String code, Throwable cause) {
        super(code, cause);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
