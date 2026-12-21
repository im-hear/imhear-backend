package com.imhear.backend.domain.market.dto;

import com.imhear.backend.domain.market.domain.PreviousClose;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;

public record QuoteChange(
        @Schema(description = "직전 거래일 종가(원)", nullable = true) String previousClose,
        @Schema(description = "종가 기준 거래일(KST)", nullable = true) LocalDate previousCloseDate,
        @Schema(description = "현재가 - 전일 종가(원)", nullable = true) String changeAmount,
        @Schema(description = "전일 대비 등락률(%, 소수점 둘째 자리 HALF_UP)", nullable = true) String changeRate,
        @Schema(description = "반올림 전 가격 차이의 방향", nullable = true) PreviousClose.Direction direction,
        @Schema(description = "전일 종가 조회 상태. 현재가의 status와 별개") PreviousCloseStatus previousCloseStatus) {
    public static QuoteChange absent(PreviousCloseStatus status) {
        return new QuoteChange(null, null, null, null, null, status);
    }
}
