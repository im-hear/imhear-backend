package com.imhear.backend.domain.market.exception;

import com.imhear.backend.global.error.BusinessErrorCode;

/**
 * 시장 조회·실시간 연결의 실패 사유 정의.
 * 기존 MarketFailure/StreamFailure를 대체하거나 실제 요청 경로에 연결하지 않는다.
 */
public enum MarketErrorCode implements BusinessErrorCode {
    /** 종목 코드가 숫자 6자리 형식이 아님 */
    MARKET_SYMBOL_INVALID,

    /** 지원하지 않는 분봉 집계 간격 */
    MARKET_BAR_INTERVAL_UNSUPPORTED,

    /** start가 end보다 이전이 아님. 누락·타입 오류는 공통 입력 검증에서 처리 */
    MARKET_BAR_RANGE_INVALID,

    /** 요청 조회 기간이 현재 계약의 7일 상한을 초과함 */
    MARKET_BAR_RANGE_TOO_LARGE,

    /** 시작·종료 시각이 UTC 집계 경계에 맞지 않거나 소수 초를 포함함 */
    MARKET_BAR_BOUNDARY_MISALIGNED,

    /** 저장소 조회는 성공했지만 해당 dataset·종목의 현재가가 없음. 종목의 존재 여부를 판정한 것은 아님 */
    QUOTE_NOT_FOUND,

    /** market.pipeline.enabled=false로 원천 저장소 연결이 꺼져 있음 */
    MARKET_DATA_DISABLED,

    /** 대체 가능한 캐시·DB 응답이 없고 일시적인 저장소 연결·타임아웃 실패가 확인됨. SQL 문법·권한·미분류 장애는 공통 INTERNAL_ERROR */
    MARKET_STORE_UNAVAILABLE,

    /** 현재가 JSON·필수 필드·가격·시각·eventId·누적 거래량 또는 orderKey 재료가 잘못됨 */
    MARKET_QUOTE_DATA_INVALID,

    /** 현재가 schemaVersion·dataset·symbol·거래소·제공자/source 또는 REST·tick 시각 계약이 일치하지 않음 */
    MARKET_QUOTE_CONTRACT_MISMATCH,

    /** 분봉 JSON·가격·거래량·version이 잘못되거나 OHLC 대소 관계가 맞지 않음 */
    MARKET_BAR_DATA_INVALID,

    /** 원천 분봉의 intervalSeconds·source·status·coverage 계약 위반 또는 원천 혼합 */
    MARKET_BAR_CONTRACT_MISMATCH,

    /** 원천 봉 시각의 중복·역순·요청 범위 이탈 또는 1분 경계 위반 */
    MARKET_BAR_SEQUENCE_INVALID,

    /** 유효한 최대 7일 요청에 원천 1분봉이 10,080개보다 많이 반환됨. 사용자 요청 범위 오류와 구분 */
    MARKET_BAR_RESULT_LIMIT_EXCEEDED,

    /** 분봉 집계 거래량 합계가 long 범위를 초과하여 Math.addExact가 실패함 */
    MARKET_BAR_AGGREGATION_OVERFLOW,

    /** 동시 연결 상한 또는 SSE writer 실행 자원 한도 초과 */
    STREAM_CAPACITY,

    /** SSE 기능이 꺼져 서비스가 구성되지 않음 */
    STREAM_DISABLED,

    /** dispatcher가 아직 준비되지 않았거나 전달·잠금·저장소 장애로 unavailable 상태가 됨 */
    STREAM_UNAVAILABLE,

    /** Kiwoom tick의 source·asOf·sourceEventId·orderKey 계약을 만족하지 않는 snapshot, 세션 종목 불일치 또는 중복 초기화 */
    STREAM_SNAPSHOT_UNORDERED,

    /** 세션의 전달 대기 큐가 bufferSize 상한을 초과함 */
    STREAM_OVERFLOW,

    /** 세션 dataset 변경 또는 동일 orderKey에 서로 다른 내용이 도착함. 단순 과거 이벤트는 제외 */
    STREAM_ORDER_CONFLICT,

    /** socket 쓰기가 writeTimeoutMillis를 넘어 watchdog이 세션을 종료함 */
    STREAM_SLOW_CLIENT,

    /** 정해진 SSE 연결 수명에 도달해 snapshot부터 재연결이 필요함. 데이터 손상 오류가 아님 */
    STREAM_RECONNECT,

    /** 열기·초기화·쓰기 시작 전에 세션이 종료되었고 더 구체적인 종료 사유가 없음 */
    STREAM_CLOSED;

    @Override
    public String code() {
        return name();
    }
}
