package com.imhear.backend.domain.market.controller;

import com.imhear.backend.domain.market.exception.MarketErrorCode;
import com.imhear.backend.global.error.ApiProblemType;
import org.springframework.http.HttpStatus;

/** MarketErrorCode의 후속 HTTP 매핑 정의. 카탈로그 Bean 등록 전까지 기존 응답에는 적용되지 않는다. */
public enum MarketApiErrorCode implements ApiProblemType {
    MARKET_SYMBOL_INVALID(MarketErrorCode.MARKET_SYMBOL_INVALID, HttpStatus.BAD_REQUEST, "종목 코드는 숫자 6자리로 입력해 주세요."),
    MARKET_BAR_INTERVAL_UNSUPPORTED(
            MarketErrorCode.MARKET_BAR_INTERVAL_UNSUPPORTED,
            HttpStatus.BAD_REQUEST,
            "분봉 간격은 1·5·15·30·60분 중에서 선택해 주세요."),
    MARKET_BAR_RANGE_INVALID(
            MarketErrorCode.MARKET_BAR_RANGE_INVALID, HttpStatus.BAD_REQUEST, "조회 시작 시각을 종료 시각보다 이전으로 지정해 주세요."),
    MARKET_BAR_RANGE_TOO_LARGE(
            MarketErrorCode.MARKET_BAR_RANGE_TOO_LARGE, HttpStatus.BAD_REQUEST, "분봉은 한 번에 최대 7일까지 조회할 수 있어요."),
    MARKET_BAR_BOUNDARY_MISALIGNED(
            MarketErrorCode.MARKET_BAR_BOUNDARY_MISALIGNED, HttpStatus.BAD_REQUEST, "조회 시작·종료 시각을 선택한 분봉 간격에 맞춰 주세요."),
    QUOTE_NOT_FOUND(MarketErrorCode.QUOTE_NOT_FOUND, HttpStatus.NOT_FOUND, "아직 수신한 시세가 없어요."),
    MARKET_DATA_DISABLED(MarketErrorCode.MARKET_DATA_DISABLED, HttpStatus.SERVICE_UNAVAILABLE, "현재 시세 조회를 제공하지 않아요."),
    MARKET_STORE_UNAVAILABLE(
            MarketErrorCode.MARKET_STORE_UNAVAILABLE,
            HttpStatus.SERVICE_UNAVAILABLE,
            "시세 저장소에 일시적으로 연결할 수 없어요. 잠시 후 다시 확인해 주세요."),
    MARKET_QUOTE_DATA_INVALID(
            MarketErrorCode.MARKET_QUOTE_DATA_INVALID,
            HttpStatus.INTERNAL_SERVER_ERROR,
            "시세 데이터를 확인하지 못했어요. 잠시 후 다시 확인해 주세요."),
    MARKET_QUOTE_CONTRACT_MISMATCH(
            MarketErrorCode.MARKET_QUOTE_CONTRACT_MISMATCH, HttpStatus.INTERNAL_SERVER_ERROR, "시세 데이터의 기준이 일치하지 않아요."),
    MARKET_BAR_DATA_INVALID(
            MarketErrorCode.MARKET_BAR_DATA_INVALID,
            HttpStatus.INTERNAL_SERVER_ERROR,
            "차트 데이터를 확인하지 못했어요. 잠시 후 다시 확인해 주세요."),
    MARKET_BAR_CONTRACT_MISMATCH(
            MarketErrorCode.MARKET_BAR_CONTRACT_MISMATCH, HttpStatus.INTERNAL_SERVER_ERROR, "차트 데이터의 기준이 일치하지 않아요."),
    MARKET_BAR_SEQUENCE_INVALID(
            MarketErrorCode.MARKET_BAR_SEQUENCE_INVALID, HttpStatus.INTERNAL_SERVER_ERROR, "차트 데이터의 시간 순서를 확인하지 못했어요."),
    MARKET_BAR_RESULT_LIMIT_EXCEEDED(
            MarketErrorCode.MARKET_BAR_RESULT_LIMIT_EXCEEDED, HttpStatus.INTERNAL_SERVER_ERROR, "차트 조회 결과를 확인하지 못했어요."),
    MARKET_BAR_AGGREGATION_OVERFLOW(
            MarketErrorCode.MARKET_BAR_AGGREGATION_OVERFLOW, HttpStatus.INTERNAL_SERVER_ERROR, "차트 거래량을 계산하지 못했어요."),
    STREAM_CAPACITY(MarketErrorCode.STREAM_CAPACITY, HttpStatus.TOO_MANY_REQUESTS, "실시간 연결이 많아요. 잠시 후 다시 연결해 주세요."),
    STREAM_DISABLED(MarketErrorCode.STREAM_DISABLED, HttpStatus.SERVICE_UNAVAILABLE, "현재 실시간 시세 연결을 제공하지 않아요."),
    STREAM_UNAVAILABLE(
            MarketErrorCode.STREAM_UNAVAILABLE, HttpStatus.SERVICE_UNAVAILABLE, "실시간 시세에 연결할 수 없어요. 잠시 후 다시 확인해 주세요."),
    STREAM_SNAPSHOT_UNORDERED(
            MarketErrorCode.STREAM_SNAPSHOT_UNORDERED, HttpStatus.SERVICE_UNAVAILABLE, "실시간 연결에 필요한 기준 시세를 기다리고 있어요."),
    STREAM_OVERFLOW(MarketErrorCode.STREAM_OVERFLOW, HttpStatus.SERVICE_UNAVAILABLE, "시세 수신이 밀렸어요. 최신 시세로 다시 연결해 주세요."),
    STREAM_ORDER_CONFLICT(
            MarketErrorCode.STREAM_ORDER_CONFLICT,
            HttpStatus.SERVICE_UNAVAILABLE,
            "시세의 순서를 확인하지 못했어요. 최신 시세로 다시 연결해 주세요."),
    STREAM_SLOW_CLIENT(MarketErrorCode.STREAM_SLOW_CLIENT, HttpStatus.SERVICE_UNAVAILABLE, "시세 수신이 지연되어 연결을 종료했어요."),
    STREAM_RECONNECT(MarketErrorCode.STREAM_RECONNECT, HttpStatus.SERVICE_UNAVAILABLE, "최신 시세로 다시 연결해 주세요."),
    STREAM_CLOSED(MarketErrorCode.STREAM_CLOSED, HttpStatus.SERVICE_UNAVAILABLE, "실시간 연결이 종료됐어요. 다시 연결해 주세요.");

    private final MarketErrorCode reason;
    private final HttpStatus status;
    private final String detail;

    MarketApiErrorCode(MarketErrorCode reason, HttpStatus status, String detail) {
        this.reason = reason;
        this.status = status;
        this.detail = detail;
    }

    public MarketErrorCode reason() {
        return reason;
    }

    @Override
    public String code() {
        return reason.code();
    }

    @Override
    public HttpStatus status() {
        return status;
    }

    @Override
    public String detail() {
        return detail;
    }

    /** 자동 재시도를 승인하지 않는다. SSE 재연결 정책은 기존 스트림 계약에서 별도로 관리한다. */
    @Override
    public boolean retryable() {
        return false;
    }
}
