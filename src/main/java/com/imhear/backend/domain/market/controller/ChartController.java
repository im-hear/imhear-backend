package com.imhear.backend.domain.market.controller;

import com.imhear.backend.domain.market.domain.ChartInterval;
import com.imhear.backend.domain.market.domain.ChartRange;
import com.imhear.backend.domain.market.dto.ChartResponse;
import com.imhear.backend.domain.market.service.ChartService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.CacheControl;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
public class ChartController {
    private final ChartService service;

    public ChartController(ChartService service) {
        this.service = service;
    }

    @GetMapping("/api/v1/charts/{symbol}")
    @Operation(summary = "종목 일봉·주봉·월봉 조회", description = "한국 거래일 기준 YYYY-MM-DD 양 끝 포함 최대 3660일. 비수정 잠정 일봉만 집계합니다.")
    @ApiResponse(responseCode = "200", description = "거래일 오름차순, 관측값이 없으면 빈 배열", useReturnTypeSchema = true)
    @ApiResponse(
            responseCode = "400",
            content =
                    @Content(
                            mediaType = "application/problem+json",
                            schema = @Schema(implementation = ProblemDetail.class)),
            description = "종목 코드, 조회 단위 또는 기간 오류")
    @ApiResponse(
            responseCode = "503",
            content =
                    @Content(
                            mediaType = "application/problem+json",
                            schema = @Schema(implementation = ProblemDetail.class)),
            description = "일봉 제공 비활성 또는 일시적 저장소 장애")
    @ApiResponse(
            responseCode = "500",
            content =
                    @Content(
                            mediaType = "application/problem+json",
                            schema = @Schema(implementation = ProblemDetail.class)),
            description = "원천 데이터 또는 내부 오류")
    public ResponseEntity<ChartResponse> chart(
            @PathVariable @Pattern(regexp = "[0-9]{6}") String symbol,
            @RequestParam ChartInterval interval,
            @RequestParam @Pattern(regexp = "[0-9]{4}-[0-9]{2}-[0-9]{2}") String start,
            @RequestParam @Pattern(regexp = "[0-9]{4}-[0-9]{2}-[0-9]{2}") String end) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(service.chart(symbol, interval, ChartRange.parse(start, end)));
    }
}
