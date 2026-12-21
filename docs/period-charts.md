# 종목별 일봉·주봉·월봉 API · BE #45

`GET /api/v1/charts/{symbol}`은 로그인 없이 조회한다. 기존 [분봉 API](market-api.md)의 시간 경계와 응답은 유지한다.
BE는 DATA가 저장한 키움 KRX 비수정 일봉만 읽는다. 증권사 조회, 백필, 분봉 합성은 수행하지 않는다.

## 호출 예시

```sh
curl 'http://localhost:8080/api/v1/charts/005930?interval=WEEK&start=2024-12-30&end=2025-01-05'
```

| 필수 입력 | 계약 |
| --- | --- |
| symbol | 숫자 6자리 문자열. 앞의 0도 보존한다. |
| interval | DAY, WEEK, MONTH 중 하나 |
| start, end | 한국 기준 YYYY-MM-DD. 같은 날도 허용하고 양 끝을 포함한다. 최대 3,660일이며 반환 봉 수도 이 값을 넘지 않는다. |

단일 조회의 상한은 약 10년을 허용하면서 메모리와 응답 크기를 제한하기 위한 BE 정책이다.
DATA의 90일 수집 창과 독립적이다. 더 긴 기간을 나누어 조회할 때는 주·월 경계에 맞춰야 하나의 봉이 둘로 잘리지 않는다.

아래는 12월 30일과 1월 2일에만 관측한 합성 예시다. 먼저 관측한 날의 정정본을 더 늦게 수집했다.

```json
{
  "schemaVersion": 1, "dataset": "live-kiwoom-paper", "symbol": "005930",
  "interval": "WEEK", "start": "2024-12-30", "end": "2025-01-05",
  "currency": "KRW", "adjusted": false, "source": "kiwoom-rest-daily",
  "coverage": "unknown",
  "bars": [
    {
      "startDate": "2024-12-30", "endDate": "2025-01-05",
      "open": "100", "high": "130", "low": "80", "close": "85",
      "volume": 100, "observedDays": 2, "partial": false, "inProgress": false,
      "status": "provisional", "fetchedAt": "2025-01-06T00:00:00Z"
    }
  ]
}
```

## FE와 Agent에서 해석할 때

- 거래일 오름차순으로 제공한다. 일봉은 거래일, 주봉은 월요일부터 일요일, 월봉은 달력의 한 달을 기준으로 한다. startDate와 endDate는 이 구간과 요청 범위가 겹치는 양 끝 날짜다.
- 시가와 종가는 각각 첫 번째와 마지막 관측일의 값이다. 고가·저가는 구간의 최댓값·최솟값이다. 가격은 원화 정수 문자열이며 거래량은 주 단위 정수 합계다. fetchedAt은 구간 내 가장 늦은 수집 시각(UTC)이다.
- partial은 요청 범위가 달력 구간을 자르면 true다. inProgress는 한국 기준 해당 일·주·월의 마지막 날이 아직 지나지 않았음을 나타낸다. 장 운영 상태를 추론하지 않는다.
- observedDays는 집계한 일봉의 수다. partial과 inProgress가 모두 false여도 수집 완전성이나 종가 확정을 보장하지 않는다. status는 provisional, coverage는 unknown이다.
- 휴장과 수집 누락을 구별하지 않는다. 관측값이 전혀 없는 구간은 봉을 만들지 않는다. 전 구간이 비면 HTTP 200과 `bars: []`를 반환한다. 이력 부족 판별은 B3 범위다.

## 오류 및 배포

오류는 공통 application/problem+json 계약을 따른다. 성공·오류 모두 no-store이며 자동 재시도하지 않는다.

| HTTP | 코드 | 조건 |
| --- | --- | --- |
| 400 | INVALID_REQUEST, CHART_RANGE_INVALID | 필수값, 종목, 단위, 날짜, 순서 또는 상한 오류 |
| 503 | CHART_SOURCE_DISABLED | 연결 비활성, KIS 또는 재현 데이터셋 |
| 503 | DEPENDENCY_UNAVAILABLE | 공통 분류기에서 일시적이라고 확인한 DB 오류 |
| 500 | CHART_DATA_INVALID | 원천·상태 불일치, OHLC·거래량 오류, 중복·역순·미래 거래일 또는 합산 오버플로 |
| 500 | INTERNAL_ERROR | 테이블 누락, 권한 등 기타 내부 오류 |

1. DATA의 `002_rest_daily.sql` 적용과 일봉 적재를 확인한다. BE 계정은 `market_rest_daily_bars` SELECT 권한이 필요하다.
2. 기존 파이프라인 DB 연결을 설정하고 `MARKET_PIPELINE_ENABLED=true`, `MARKET_DATASET=live-kiwoom-paper` 또는 `live-kiwoom-real`로 실행한다. 기본 live-paper에서는 차트를 제공하지 않는다.
3. INFRA의 기존 Nginx 허용 목록에 GET /api/v1/charts/숫자6자리 경로와 쿼리 전달을 추가해야 외부에서 접근할 수 있다. 이번 변경은 BE 범위다.

## 로컬 검증

신규 경로라 기준 커밋 e28ca04에는 직접 비교할 응답이 없다. JDK 21, 임시 MySQL 8.4, DATA 스키마에 매일 10주씩 넣은 합성 일봉 3,660건으로 측정했다. 휴일도 포함한 최대 행 수 검사용 데이터다. HTTP 연결을 재사용하고 구간마다 10회 예열 후 100회 순차 요청했다.

| 요청 | 반환 봉 수 | p50 (ms) | p95 (ms) |
| --- | ---: | ---: | ---: |
| DAY 30일 | 30 | 3.25 | 4.95 |
| WEEK 365일 | 53 | 3.76 | 5.22 |
| MONTH 3,660일 | 121 | 11.36 | 14.95 |
| DAY 3,660일 | 3,660 | 12.98 | 16.61 |

요청당 SELECT 1회 후 순서대로 집계한다. 30일 범위의 EXPLAIN은 PRIMARY range였다. 관측일 수와 거래량 합계로 별도 수정주가와 다른 데이터셋의 배제를 검사했다. 정정 후 종가 96 → 102 반영, 출처 변조와 테이블 누락 시 오류 분리도 확인했다. 운영 부하와 동시 접속 성능은 측정하지 않았다.
