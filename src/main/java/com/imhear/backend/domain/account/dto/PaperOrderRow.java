package com.imhear.backend.domain.account.dto;

public record PaperOrderRow(
        String orderNumber,
        String symbol,
        String side,
        long quantity,
        long price,
        long filledQuantity,
        long remainingQuantity) {
    public enum Status {
        OPEN,
        PARTIAL,
        FILLED,
        UNCONFIRMED
    }

    // 취소·정정 등으로 사라진 잔량을 체결량으로 추정하지 않는다.
    public Status getStatus() {
        if (filledQuantity + remainingQuantity != quantity) return Status.UNCONFIRMED;
        if (filledQuantity == quantity) return Status.FILLED;
        return filledQuantity == 0 ? Status.OPEN : Status.PARTIAL;
    }
}
