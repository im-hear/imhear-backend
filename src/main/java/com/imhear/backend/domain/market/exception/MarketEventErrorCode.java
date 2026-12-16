package com.imhear.backend.domain.market.exception;

/**
 * Kafka 검역·Outbox 내부 진단용 사유 정의.
 * HTTP 업무 오류 계약을 구현하지 않으며 기존 decoder/worker의 문자열 처리를 아직 바꾸지 않는다.
 */
public enum MarketEventErrorCode {
    /** 이벤트 payload가 없거나 1 MiB 상한을 초과함 */
    INVALID_SIZE,

    /** Kafka key가 없거나 6자리 종목 코드가 아니거나 payload의 symbol과 다름 */
    INVALID_KEY,

    /** 이벤트 topic이 현재 dataset의 derived.v1 topic과 다름 */
    WRONG_TOPIC,

    /** JSON이 없거나 최상위 객체가 아님. 구문 오류는 MALFORMED_EVENT/INVALID_UTF8 등 기존 검증 경로와 구분 */
    INVALID_JSON,

    /** schemaVersion이 정수 1이 아님 */
    UNSUPPORTED_VERSION,

    /** 이벤트 dataset이 명시적으로 설정한 dataset과 다름 */
    WRONG_DATASET,

    /** data 필드가 객체가 아님 */
    INVALID_DATA,

    /** 지원하지 않는 이벤트 type. 알려진 bar·alert의 처리 보류는 예외가 아님 */
    UNSUPPORTED_TYPE,

    /** 시장이 KRX가 아니거나 통화가 KRW가 아님 */
    INVALID_MARKET,

    /** 현재가 source가 kiwoom-ticks가 아니거나 coverage가 unknown이 아님 */
    INVALID_SOURCE,

    /** eventId가 dataset·symbol·quote.updated·sourceEventId로 만든 SHA-256 식별자와 일치하지 않음 */
    INVALID_EVENT_ID,

    /** 가격이 양의 최대 12자리 정수 문자열이 아니거나 선행 0을 포함함 */
    INVALID_PRICE,

    /** asOf 또는 receivedAt이 마이크로초보다 세밀함 */
    INVALID_TIME_PRECISION,

    /** orderKey의 길이·시각 접두사 또는 누적 거래량의 범위/접미사 계약 위반 */
    INVALID_ORDER_KEY,

    /** sample 값이 boolean이 아니거나 replay dataset 여부와 일치하지 않음 */
    INVALID_SAMPLE,

    /** JSON 파싱·시각 파싱·숫자 변환 등 개별 사유로 분류되지 않은 이벤트 해석 실패 */
    MALFORMED_EVENT,

    /** 정규화하는 이벤트 JSON의 중첩 깊이가 32를 초과함 */
    EXCESSIVE_DEPTH,

    /** 이벤트를 UTF-8 문자열로 엄격하게 디코딩할 수 없음 */
    INVALID_UTF8,

    /** 문자열이어야 하는 필드가 없거나 타입이 다름 */
    MISSING_OR_INVALID_FIELD,

    /** 이벤트 식별자가 64자리 소문자 16진수 형식이 아님 */
    INVALID_ID,

    /** 현재가 전달용 Outbox 행을 해석했지만 quote 이벤트가 아님. dispatcher 내부 진단 사유 */
    STREAM_INVALID_OUTBOX;

    public String code() {
        return name();
    }
}
