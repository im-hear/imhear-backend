package com.imhear.backend.domain.market.controller;

import com.imhear.backend.domain.market.dto.MarketData;
import com.imhear.backend.domain.market.service.MarketService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Instant;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "시장 시세", description = "현재가와 수집된 분봉 조회")
class MarketController {
    private final MarketService service;

    MarketController(MarketService service) {
        this.service = service;
    }

    @GetMapping("/quotes/{symbol}")
    @Operation(
            summary = "종목 현재가 조회",
            description =
                    "Redis를 먼저 읽고 캐시 누락·장애 시 MySQL로 조회합니다. 직전 거래일 종가와 등락을 함께 제공합니다. 전일 종가를 확인할 수 없으면 등락은 null이며 previousCloseStatus로 사유를 구분합니다.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "원천 시각과 상태를 포함한 최근 수신 시세"),
        @ApiResponse(
                responseCode = "400",
                description = "6자리 종목 코드가 아님",
                content = @Content(schema = @Schema(implementation = MarketData.ApiError.class))),
        @ApiResponse(
                responseCode = "404",
                description = "수신한 시세 없음",
                content = @Content(schema = @Schema(implementation = MarketData.ApiError.class))),
        @ApiResponse(
                responseCode = "503",
                description = "저장소 미연결·장애 또는 잘못된 원천 데이터",
                content = @Content(schema = @Schema(implementation = MarketData.ApiError.class)))
    })
    MarketData.Quote quote(@Parameter(description = "KRX 종목 코드", example = "005930") @PathVariable String symbol) {
        return service.quote(symbol);
    }

    @GetMapping("/quotes/{symbol}/snapshot")
    @Operation(
            summary = "종목 현재가 DB 스냅샷 조회",
            description =
                    "Redis를 사용하지 않고 MySQL 최신가를 조회합니다. 복구 시 orderKey를 비교하며, REST 보완 시세는 sourceEventId/orderKey가 null입니다. 현재가 DB 장애 시 캐시로 대체하지 않습니다. 전일 종가 조회 결과는 previousCloseStatus로 구분합니다.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "DB 기준 최근 수신 시세"),
        @ApiResponse(
                responseCode = "400",
                description = "잘못된 종목 코드",
                content = @Content(schema = @Schema(implementation = MarketData.ApiError.class))),
        @ApiResponse(
                responseCode = "404",
                description = "수신한 시세 없음",
                content = @Content(schema = @Schema(implementation = MarketData.ApiError.class))),
        @ApiResponse(
                responseCode = "503",
                description = "DB 미연결·장애 또는 잘못된 원천 데이터",
                content = @Content(schema = @Schema(implementation = MarketData.ApiError.class)))
    })
    MarketData.Quote snapshot(@Parameter(description = "KRX 종목 코드", example = "005930") @PathVariable String symbol) {
        return service.snapshotWithChange(symbol);
    }

    @GetMapping("/bars/{symbol}")
    @Operation(
            summary = "종목 분봉 조회",
            description = "[start,end), 최대 7일. UTC 기준 분봉 간격 경계에 맞춰 조회합니다. 미수집 구간을 채우지 않으며 모든 봉은 잠정 집계입니다.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "수집된 봉 목록. 빈 범위는 bars=[]"),
        @ApiResponse(
                responseCode = "400",
                description = "잘못된 코드·시간 범위·분봉 간격",
                content = @Content(schema = @Schema(implementation = MarketData.ApiError.class))),
        @ApiResponse(
                responseCode = "503",
                description = "저장소 미연결·장애 또는 잘못된 원천 데이터",
                content = @Content(schema = @Schema(implementation = MarketData.ApiError.class)))
    })
    MarketData.Bars bars(
            @Parameter(description = "KRX 종목 코드", example = "005930") @PathVariable String symbol,
            @Parameter(description = "시작 시각(포함)", example = "2026-12-03T00:00:00Z") @RequestParam Instant start,
            @Parameter(description = "종료 시각(미포함)", example = "2026-12-03T00:05:00Z") @RequestParam Instant end,
            @Parameter(
                            description = "집계 간격(분)",
                            schema = @Schema(allowableValues = {"1", "5", "15", "30", "60"}),
                            example = "5")
                    @RequestParam(defaultValue = "1")
                    int intervalMinutes) {
        return service.bars(symbol, start, end, intervalMinutes);
    }
}
