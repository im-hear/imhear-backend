# Market 예외 정의

상태: **정의만 추가, 실제 요청 경로에는 미연결**. 후속 market 리팩터링에서 사용할 구체적 실패 사유다.
기존 MarketService·MarketFailure·MarketErrors·SSE·Kafka 코드는 변경하지 않는다. 기존 공개 code/message·HTTP 상태·재연결 정책도 그대로다.

- 업무 사유: [MarketErrorCode](../src/main/java/com/imhear/backend/domain/market/exception/MarketErrorCode.java). HTTP 의존성 없음.
- HTTP/한국어 안내: [MarketApiErrorCode](../src/main/java/com/imhear/backend/domain/market/controller/MarketApiErrorCode.java).
- 이 PR에서는 ApiProblemCatalog Bean을 등록하지 않는다. 아래 HTTP 상태는 후속 연결용 정의이며 현재 응답표가 아니다.
- 원시 오류 메시지·SQL·계좌·토큰·입력값을 enum 문구에 붙이지 않는다.

## 실패 조건

| 구분 | 코드 | 후속 HTTP | 발생 조건·판별 근거 |
| --- | --- | --- | --- |
| 입력 | `MARKET_SYMBOL_INVALID` | 400 | 종목 코드가 숫자 6자리 형식이 아님 (`MarketService.validateSymbol`) |
| 입력 | `MARKET_BAR_INTERVAL_UNSUPPORTED` | 400 | 지원하지 않는 분봉 집계 간격 (`MarketService.bars`) |
| 입력 | `MARKET_BAR_RANGE_INVALID` | 400 | start가 end보다 이전이 아님. 누락·타입 오류는 공통 입력 검증에서 처리 (`MarketService.bars`) |
| 입력 | `MARKET_BAR_RANGE_TOO_LARGE` | 400 | 요청 조회 기간이 현재 계약의 7일 상한을 초과함 (`MarketService.bars`) |
| 입력 | `MARKET_BAR_BOUNDARY_MISALIGNED` | 400 | 시작·종료 시각이 UTC 집계 경계에 맞지 않거나 소수 초를 포함함 (`MarketService.bars/aligned`) |
| 조회 | `QUOTE_NOT_FOUND` | 404 | 저장소 조회는 성공했지만 해당 dataset·종목의 현재가가 없음. 종목의 존재 여부를 판정한 것은 아님 (`MarketService.quote/snapshot`) |
| 연결 | `MARKET_DATA_DISABLED` | 503 | market.pipeline.enabled=false로 원천 저장소 연결이 꺼져 있음 (`MarketConfiguration.disconnectedPipeline`) |
| 연결 | `MARKET_STORE_UNAVAILABLE` | 503 | 대체 가능한 캐시·DB 응답이 없고 일시적인 저장소 연결·타임아웃 실패가 확인됨. SQL 문법·권한·미분류 장애는 공통 INTERNAL_ERROR (`MarketService.quote/snapshot/bars; DatabaseFailures`) |
| 데이터 | `MARKET_QUOTE_DATA_INVALID` | 500 | 현재가 JSON·필수 필드·가격·시각·eventId·누적 거래량 또는 orderKey 재료가 잘못됨 (`MarketService.document/decodeQuote/orderKey`) |
| 데이터 | `MARKET_QUOTE_CONTRACT_MISMATCH` | 500 | 현재가 schemaVersion·dataset·symbol·거래소·제공자/source 또는 REST·tick 시각 계약이 일치하지 않음 (`MarketService.decodeQuote`) |
| 데이터 | `MARKET_BAR_DATA_INVALID` | 500 | 분봉 JSON·가격·거래량·version이 잘못되거나 OHLC 대소 관계가 맞지 않음 (`MarketService.document/bars/price/volume/positiveLong`) |
| 데이터 | `MARKET_BAR_CONTRACT_MISMATCH` | 500 | 원천 분봉의 intervalSeconds·source·status·coverage 계약 위반 또는 원천 혼합 (`MarketService.bars`) |
| 데이터 | `MARKET_BAR_SEQUENCE_INVALID` | 500 | 원천 봉 시각의 중복·역순·요청 범위 이탈 또는 1분 경계 위반 (`MarketService.bars`) |
| 데이터 | `MARKET_BAR_RESULT_LIMIT_EXCEEDED` | 500 | 유효한 최대 7일 요청에 원천 1분봉이 10,080개보다 많이 반환됨. 사용자 요청 범위 오류와 구분 (`MarketService.bars`) |
| 데이터 | `MARKET_BAR_AGGREGATION_OVERFLOW` | 500 | 분봉 집계 거래량 합계가 long 범위를 초과하여 Math.addExact가 실패함 (`MarketService.aggregate`) |
| SSE | `STREAM_CAPACITY` | 429 | 동시 연결 상한 또는 SSE writer 실행 자원 한도 초과 (`QuoteStreamHub.subscribe; QuoteStreamErrors`) |
| SSE | `STREAM_DISABLED` | 503 | SSE 기능이 꺼져 서비스가 구성되지 않음 (`QuoteStreamController`) |
| SSE | `STREAM_UNAVAILABLE` | 503 | dispatcher가 아직 준비되지 않았거나 전달·잠금·저장소 장애로 unavailable 상태가 됨 (`QuoteOutboxDispatcher.requireAvailable/poll`) |
| SSE | `STREAM_SNAPSHOT_UNORDERED` | 503 | Kiwoom tick의 source·asOf·sourceEventId·orderKey 계약을 만족하지 않는 snapshot, 세션 종목 불일치 또는 중복 초기화 (`StreamQuote.snapshot; QuoteStreamHub.Session.initialize`) |
| SSE | `STREAM_OVERFLOW` | 503 | 세션의 전달 대기 큐가 bufferSize 상한을 초과함 (`QuoteStreamHub.Session.offer`) |
| SSE | `STREAM_ORDER_CONFLICT` | 503 | 세션 dataset 변경 또는 동일 orderKey에 서로 다른 내용이 도착함. 단순 과거 이벤트는 제외 (`QuoteStreamHub.Session.offer`) |
| SSE | `STREAM_SLOW_CLIENT` | 503 | socket 쓰기가 writeTimeoutMillis를 넘어 watchdog이 세션을 종료함 (`QuoteStreamHub.Session.expireWrite`) |
| SSE | `STREAM_RECONNECT` | 503 | 정해진 SSE 연결 수명에 도달해 snapshot부터 재연결이 필요함. 데이터 손상 오류가 아님 (`QuoteStreamService.write`) |
| SSE | `STREAM_CLOSED` | 503 | 열기·초기화·쓰기 시작 전에 세션이 종료되었고 더 구체적인 종료 사유가 없음 (`QuoteStreamHub.Session.initialize; QuoteStreamService.write`) |

고정 한국어 공개 문구는 MarketApiErrorCode에 정의한다. 데이터 정합성 위반은 저장된 내부 읽기 모델/계약의 실패이므로 500으로 정의한다. 현재 구현처럼 일괄 503으로 연결하지 않는다. 원천에 직접 HTTP 요청하는 기능은 현재 범위가 아니므로 502/504를 추정해서 추가하지 않는다.
집계 SHA-256 부재 등 일반적인 구현 결함, SQL 문법·스키마·권한 및 분류되지 않은 DB 오류는 공통 INTERNAL_ERROR로 처리하며 도메인별 가짜 원인을 만들어 붙이지 않는다.

## 오류로 바꾸지 않는 상태

| 상태 | 유지할 동작 |
| --- | --- |
| Redis 캐시 누락·장애·손상 | DB 조회로 복구. DB가 성공하면 정상 응답 |
| stale/future/unverified/sample 시세 | 원천 시각·출처·상태를 보존한 시세 응답. 지연 자체를 실패·0원으로 치환하지 않음 |
| 분봉 없음·일부 시간 누락 | bars=[] 또는 관측된 봉만 반환. BARS_NOT_FOUND/가상 봉 생성 안 함 |
| 현재가 없음 | 조회 성공 뒤 값이 없을 때만 QUOTE_NOT_FOUND. 종목 미상장/존재하지 않음을 단정하지 않음 |
| 더 과거인 SSE 이벤트·동일 내용의 중복 | 기존 순서·멱등 처리로 무시. 충돌 오류 아님 |
| 사용자의 정상 연결 종료·화면 이탈 | 세션 정리. 내부 오류로 처리하지 않음 |

## 내부 이벤트 검증·검역 사유

[MarketEventErrorCode](../src/main/java/com/imhear/backend/domain/market/exception/MarketEventErrorCode.java)는 기존 QuoteEventDecoder·QuoteOutboxDispatcher의 21개 진단 사유를 enum으로 정의한다.
HTTP용 BusinessErrorCode/ApiProblemType을 구현하지 않으며 공개 카탈로그에 등록하지 않는다. 원문/비밀값 없이 고정 식별자만 기록한다. 실제 decoder·검역 동작은 아직 기존 문자열 계약을 사용한다.

| 코드 | 발생 조건 |
| --- | --- |
| `INVALID_SIZE` | 이벤트 payload가 없거나 1 MiB 상한을 초과함 |
| `INVALID_KEY` | Kafka key가 없거나 6자리 종목 코드가 아니거나 payload의 symbol과 다름 |
| `WRONG_TOPIC` | 이벤트 topic이 현재 dataset의 derived.v1 topic과 다름 |
| `INVALID_JSON` | JSON이 없거나 최상위 객체가 아님. 구문 오류는 MALFORMED_EVENT/INVALID_UTF8 등 기존 검증 경로와 구분 |
| `UNSUPPORTED_VERSION` | schemaVersion이 정수 1이 아님 |
| `WRONG_DATASET` | 이벤트 dataset이 명시적으로 설정한 dataset과 다름 |
| `INVALID_DATA` | data 필드가 객체가 아님 |
| `UNSUPPORTED_TYPE` | 지원하지 않는 이벤트 type. 알려진 bar·alert의 처리 보류는 예외가 아님 |
| `INVALID_MARKET` | 시장이 KRX가 아니거나 통화가 KRW가 아님 |
| `INVALID_SOURCE` | 현재가 source가 kiwoom-ticks가 아니거나 coverage가 unknown이 아님 |
| `INVALID_EVENT_ID` | eventId가 dataset·symbol·quote.updated·sourceEventId로 만든 SHA-256 식별자와 일치하지 않음 |
| `INVALID_PRICE` | 가격이 양의 최대 12자리 정수 문자열이 아니거나 선행 0을 포함함 |
| `INVALID_TIME_PRECISION` | asOf 또는 receivedAt이 마이크로초보다 세밀함 |
| `INVALID_ORDER_KEY` | orderKey의 길이·시각 접두사 또는 누적 거래량의 범위/접미사 계약 위반 |
| `INVALID_SAMPLE` | sample 값이 boolean이 아니거나 replay dataset 여부와 일치하지 않음 |
| `MALFORMED_EVENT` | JSON 파싱·시각 파싱·숫자 변환 등 개별 사유로 분류되지 않은 이벤트 해석 실패 |
| `EXCESSIVE_DEPTH` | 정규화하는 이벤트 JSON의 중첩 깊이가 32를 초과함 |
| `INVALID_UTF8` | 이벤트를 UTF-8 문자열로 엄격하게 디코딩할 수 없음 |
| `MISSING_OR_INVALID_FIELD` | 문자열이어야 하는 필드가 없거나 타입이 다름 |
| `INVALID_ID` | 이벤트 식별자가 64자리 소문자 16진수 형식이 아님 |
| `STREAM_INVALID_OUTBOX` | 현재가 전달용 Outbox 행을 해석했지만 quote 이벤트가 아님. dispatcher 내부 진단 사유 |

DUPLICATE·STALE은 정상 멱등/순서 처리 결과다. 알려진 bar/alert의 DEFERRED_BAR·DEFERRED_ALERT 역시 현재 소비 범위에 따른 처리 보류이며 예외로 재정의하지 않는다.
검역 저장소·offset commit·dispatcher 잠금 실패 같은 운영/영속성 실패는 메시지 형식 오류로 바꾸면 안 된다. 기존 미완료 offset 재처리/재시도 경계를 유지한다.

## 기존 코드와의 연결 경계

| 현재 코드/처리 | 후속 정의 |
| --- | --- |
| INVALID_MARKET_QUERY | 종목 형식·간격·범위·기간 상한·정렬 경계의 5개 입력 코드로 구분 |
| MARKET_UNAVAILABLE | 연결 비활성·확인된 일시 저장소 장애·각 데이터 위반으로 구분. 일반 내부 오류는 공통 INTERNAL_ERROR |
| QUOTE_NOT_FOUND | 식별자와 의미 유지 |
| STREAM_* 공개 코드 | 식별자는 유지하고 각 발생 조건·문구를 명시. 아직 신규 enum을 기존 StreamFailure/Advice에 연결하지 않음 |
| STREAM_INVALID_OUTBOX 및 Kafka 검역 사유 | 내부 이벤트 진단·검역 계약. HTTP 예외로 등록하지 않음 |

이 enum의 retryable은 모두 false다. 자동 재시도 구현·승인을 뜻하지 않는다. 기존 SSE의 제한 재연결 플래그와 EOF/backoff 정책은 변경하지 않는다.
STREAM_*의 HTTP 매핑은 **응답 시작 전**에만 사용한다. 응답 시작 후에는 HTTP 상태를 다시 쓰지 않고 기존 stream.error/세션 close로 처리한다. STREAM_SLOW_CLIENT는 쓰기가 막혀 오류 프레임조차 전달되지 않을 수 있다.

후속 연결은 API·FE 소비자 계약과 적용 순서를 정한 별도 작업이다. 기존 catch(RuntimeException)이 새 예외를 다시 MARKET_UNAVAILABLE로 덮어쓰지 않게 정리하고, 카탈로그 Bean 등록·발생 지점의 구체 코드 선택·cause 보존·실제 MVC/SSE 회귀 검사를 함께 수행한다.
코드 정의만으로 해당 구분이 실제 서비스에 적용되었다고 보고하지 않는다.

## 검증·성능 범위

정의의 누락/중복·공통 카탈로그 등록 가능 여부와 대표 HTTP 변환은 테스트용 Controller/명시적 등록으로 검증한다.
운영 Bean·분기·SQL·스케줄·SSE 경로를 추가/수정하지 않으므로 런타임 요청 성능 영향은 없다. 기존 전체 Maven verify로 호환성을 확인한다.
