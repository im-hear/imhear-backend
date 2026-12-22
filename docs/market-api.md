# 파이프라인 시세 읽기 API v1

연결 이슈: BE #5·#16·#43, im-hear/imhear-market-data#33, im-hear/imhear-frontend#16. 증권사 원천을 직접 재조회하거나 계좌·주문을 실행하지 않는다.
DATA의 `processing_latest` / `processing_bars` / `processing_reference` 및 Redis hash payload를 소비한다. 테이블 마이그레이션·쓰기·캐시 복구는 DATA 소유다.

기간 차트는 [일봉·주봉·월봉 계약](period-charts.md)을 따른다. 분봉과 조회 시간 경계가 다르다.

## 시세 코드와 검증

현재가·분봉·기간 차트는 [domain/market](../src/main/java/com/imhear/backend/domain/market)에서 관리한다.
조회는 `controller → service → repository` 순서로 처리한다. `config/PipelineConnections`가 시세와 일봉 조회에 같은 읽기 전용 연결을 제공한다.
Kafka 소비는 `events`, 현재가 SSE는 `stream`에서 처리한다. 설정 키와 HTTP 경로는 패키지 이동 전과 같다.

JDK 21에서 저장소 루트 기준으로 구조와 기존 오류 응답을 확인한다.

```sh
./mvnw -B -ntp -Dtest=MarketLayerArchitectureTests,ErrorHandlingArchitectureTests,MarketErrorDefinitionTests,MarketQuoteContractTests test
```

전체 시세 통합 검증에는 비어 있는 로컬 테스트 환경을 사용한다. 아래 명령은 인접한 DATA 저장소와 해당 Python 가상환경이 있는 경우에 적용한다.
MySQL 13306, Redis 16379, Kafka 19092 포트를 사용하며 외부 증권사에 접속하지 않는다.

```sh
docker compose -p imhear-market-test -f ../DATA/compose.pipeline.yaml up -d --wait mysql redis kafka
PYTHONPATH=../DATA/src ../DATA/.venv/bin/python tools/seed-kiwoom-api-check.py
PIPELINE_INTEGRATION=true ./mvnw -B -ntp -Dmarket.benchmark=true clean verify
docker compose -p imhear-market-test -f ../DATA/compose.pipeline.yaml down
```

### #48 패키지 통합 검증

JDK 21에서 위 통합 검증으로 Market 테스트 127건이 모두 통과했다. 실제 MySQL을 연결한 MockMvc 스냅샷 조회는 30회 예열 후 200회 측정했고 p95는 3.573 ms였다.

아래 명령을 원본 → 변경본 → 변경본 → 원본 순으로 실행했다. 표는 버전별 2회 실행에서 얻은 총 6개 회차별 p95의 중앙값과 범위다. 외부 I/O와 HTTP 전송 시간은 제외했다.

```sh
./mvnw -B -ntp -Dmarket.benchmark=true -Dtest=MarketPerformanceTests,QuoteStreamPerformanceTests test
```

| 회차별 측정 대상 | 967912b (ms) | 47e57ef (ms) |
| --- | --- | --- |
| 현재가 10,000회 | 0.009 (0.005–0.026) | 0.008 (0.006–0.021) |
| 1분봉 1,440개 집계 100회 | 15.32 (8.76–18.50) | 16.65 (9.45–46.69) |
| SSE 구독자 100명 대상 발행 1,000회 | 0.015 (0.012–0.023) | 0.0145 (0.013–0.018) |

분봉 집계는 변경본 첫 실행에서 p95가 최대 46.69 ms까지 늘었다. 두 번째 실행의 최댓값은 16.68 ms였다. 편차가 커서 이 측정만으로 성능 변화의 원인을 판단하기 어렵다.

## HTTP 계약

로컬 Swagger UI는 `http://127.0.0.1:8080/swagger-ui/index.html`, OpenAPI는 `/v3/api-docs`다.
현재가·분봉 파라미터 예제와 400/404/503 응답을 제공한다. Spring Boot 4.0 호환 계열인
springdoc 3.0.3을 사용한다([공식 호환표](https://springdoc.org/#what-is-the-compatibility-matrix-of-springdoc-openapi-with-spring-boot)).
`local` 프로필에서만 기본 활성화하고, `API_DOCS_ENABLED`로 명시적으로 변경할 수 있다.

- `GET /api/v1/quotes/{symbol}`: 6자리 종목 코드. `schemaVersion=1`, 서버 설정 dataset, symbol, price(양의 정수 원화 문자열), currency=KRW, 원천 eventTime인 asOf, receivedAt, eventId, source=kis-ticks 또는 kiwoom-ticks, status, sample, coverage=unknown, maxAgeSeconds, policyVersion=provisional-v1. 전일 대비 필드는 아래 표를 따른다.
- status는 fresh/stale/future/sample. 기본 30초는 DATA의 임시 표시 정책을 맞춘 설정값이며 장 운영 상태·주문 허가가 아니다. 휴장·장외를 임의로 추론하지 않는다.
- `GET /api/v1/bars/{symbol}?start=2026-12-03T00:00:00Z&end=2026-12-03T01:00:00Z&intervalMinutes=5`: offset 포함 시각, [start,end), 최대 7일, 1/5/15/30/60분. 양 끝은 UTC 간격 경계에 맞춘다.
- 분봉 응답: schemaVersion/dataset/symbol/start/end/intervalMinutes/source/coverage/sample/bars. 각 봉은 start/intervalSeconds, open/high/low/close(원화 문자열), volume(정수), revision(불투명 문자열), observedMinutes, source/status=provisional/coverage=unknown.
- 빈 봉을 생성하지 않는다. 빈 범위는 bars=[]이며 미수집·거래 없음·완전한 이력을 구분할 근거가 없다는 안내를 제공한다. 마지막 관측 분을 확정 봉으로 표시하지 않는다.
- revision은 구성 분봉 start/version의 SHA-256이다. Python CLI revision과 동일 알고리즘/값을 보장하지 않으며 값의 대소로 순서를 비교하지 않는다. 같은 API의 이전 revision과 달라졌는지만 비교한다.
- 읽기 API는 `Cache-Control: no-store`. dataset은 요청 파라미터로 받지 않는다.

## 직전 거래일 대비 변화

일반 현재가와 `/snapshot` 모두 최종 선택한 Tick의 `asOf`를 한국 시간으로 변환한다.
종가 조회가 끝나면 성공 여부와 관계없이 원래 체결 시각과 유효 시간으로 현재가의 신선도를 다시 판정한다.
조회 중 유효 시간을 넘긴 경우 가격과 `asOf`는 유지하고 `status`는 `stale`로 반환한다.
stale도 해당 시세의 날짜를 쓴다. DATA가 `processing_reference`에 등록한
`(dataset, symbol, business_date)` 한 건만 조회한다. 주말·휴일을 건너뛴 직전 거래일은
DATA가 등록하는 `reference_date`를 따른다. BE는 기준일이 시세일보다 앞서는지 검사하며
거래소 달력을 독립적으로 검증하지 않는다. 잠정 일봉이나 임의의 과거 Tick으로 보충하지 않는다.

| 응답 필드 | 형식과 의미 | 합성 예시 |
| --- | --- | --- |
| previousClose | 직전 거래일 종가, 원화 정수 문자열 | `"73000"` |
| previousCloseDate | 해당 종가의 거래일 | `"2026-12-18"` |
| changeAmount | 현재가 75000원에서 종가를 뺀 원화 문자열 | `"2000"` |
| changeRate | 등락금액 × 100 ÷ 종가, BigDecimal로 최종 결과만 소수 둘째 자리 HALF_UP | `"2.74"` |
| direction | 반올림 전 등락금액 부호에 따라 UP, DOWN, FLAT | `"UP"` |
| previousCloseStatus | 현재가 신선도 status와 독립적인 종가 상태 | `"AVAILABLE"` |

종가가 유효한 AVAILABLE에서만 비교한다. 보합은 `"0"`, `"0.00"`, `"FLAT"`이다.
다음 상태에서도 현재가 조회는 200으로 유지하고 위 표의 첫 다섯 필드를 모두 null로 반환한다.

- MISSING — 신규 상장 등으로 일치하는 등록 내역이 없음
- INVALID — 종목·데이터셋·시세일 불일치, 당일·미래 기준일 또는 유효하지 않은 종가
- UNAVAILABLE — 종가 DB 조회 실패. 테이블과 SELECT 권한도 확인한다.
  Micrometer 카운터 `market.previous.close.failures`는 이 실패만 건별로 집계한다. 미등록(MISSING)은 제외한다.
- NOT_APPLICABLE — sample, future 또는 시세 시각이 없는 REST 보완값. 종가 조회를 생략한다.

### #43 검증 기록

리뷰 반영 전후에 JDK 21에서 `./mvnw -Dmarket.benchmark=true -Dtest=MarketPerformanceTests test`로
단일 스레드의 현재가 조회를 비교했다. 고정 시계와 메모리 저장소(종가 미등록)를 사용해
회차별 2,000회 예열 후 10,000건씩 3회 측정했다. p95는 8c86740에서 0.027/0.005/0.005 ms,
신선도 재판정 적용 후 0.017/0.009/0.003 ms였다. 회차별 편차가 있어 속도 개선으로 해석하지 않는다.
HTTP와 실제 저장소 지연은 이 측정에서 제외했다. 추가 종가 조회가 없는지는 HTTP 계약 테스트에서 검증한다.

#### 최초 종가 기능 추가 시 측정 결과

비교 가능한 시세에 한해 Redis 적중 시에도 MySQL 조회가 1회 추가된다.
DB 대체 조회와 스냅샷은 Tick 1회와 종가 1회다. MySQL 8.4 EXPLAIN 결과는 PRIMARY, const, rows=1이다.
SSE 재연결 내부 조회는 종가를 읽지 않는다. DB 지연 시 기존 연결·쿼리 타임아웃의 영향을 받을 수 있다.

로컬 JDK 21, 임시 Redis 7.2와 MySQL 8.4, 합성 시세 한 종목으로 측정했다.
HTTP 연결을 재사용하고 각 경로에서 10회 예열 후 100회 순차 요청했다. 단일 실행 결과로 운영 부하를 대표하지 않는다.

| 경로 | develop e28ca04 p50 / p95 (ms) | #43 p50 / p95 (ms) |
| --- | --- | --- |
| Redis 적중 | 2.40 / 3.18 | 3.15 / 4.05 |
| DB 스냅샷 | 2.13 / 3.32 | 2.69 / 3.58 |

Redis 키 제거 후 DB 대체 조회, 종가 행 불일치와 테이블 접근 실패를 각각 확인했다.
로컬 FE `getQuote`와 Agent `_decode`에 정상 HTTP 응답을 전달해 기존 현재가 필드가 유지됨을 확인했다.
화면 표시와 Agent의 등락 필드 활용은 각 소비자에서 별도로 구현한다.

## 실패

400 INVALID_MARKET_QUERY: 잘못된 코드·간격·범위·시각. 404 QUOTE_NOT_FOUND: 원천 조회 성공이나 시세 없음. 503 MARKET_UNAVAILABLE: 미연결/저장소 장애/손상된 payload. 오류는 code/message만 반환하며 내부 예외/설정을 노출하지 않는다.

캐시 없음/장애/잘못된 종목·payload는 DB로 폴백한다. stale 캐시는 DB에서 갱신을 시도하되 DB 장애 시 원천 시각을 보존한 stale 값만 제공한다. 실패를 0원·fixture·현재 시각으로 대체하지 않는다. API에는 거래 허용 플래그가 없다.

## 범위

이번 기능은 공개 시장 시세 조회다. 원천 이용 범위·공개 배포 정책은 출시 전 확인한다. 계좌 접근/인증·주문·뉴스·과거 일봉 병합은 후속이다. frontend의 다른 페이지가 예시인 상태와 종목 상세의 연결 상태를 명확히 구분한다.

## 실행과 연결

기존 market-data의 compose.pipeline.yaml로 MySQL·Redis를 기동하고 DATA의 마이그레이션/수집/가공 Worker를 실행한다. 서버는 스키마를 생성/수정하지 않는다. DB 계정에는 processing_latest, processing_bars, processing_reference의 SELECT만 부여하는 것을 배포 기준으로 한다.

Spring 실행 환경에 MARKET_PIPELINE_ENABLED=true, MARKET_DATASET=live-paper와 MARKET_DB_URL/USER/PASSWORD, MARKET_REDIS_HOST/PORT/USER/PASSWORD/DATABASE를 주입한다. 로컬 포트는 MySQL 13306·Redis 16379. DB URL은 connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true&connectTimeout=2000&socketTimeout=3000 옵션을 사용한다. UTC 세션을 고정해 DATETIME 분 경계를 운영체제 시간대와 분리한다.

Spring은 .env를 자동 로드하지 않는다. 터미널 환경에 설정한 뒤 Java 21에서 `./mvnw.cmd spring-boot:run`으로 기동한다. Compose는 로컬 .env를 읽고 컨테이너에서 호스트 저장소로 연결할 기본 호스트는 host.docker.internal이다. 컨테이너 내 127.0.0.1은 MySQL/Redis 호스트가 아니다. DB/KIS 키를 VITE_* 또는 브라우저에 주입하지 않는다.

Hikari 연결 대기 3초·최대 4개·readOnly, JDBC 쿼리 3초, Redis 연결/명령 2초로 제한한다. KIS 자격 증명은 이 API에 필요하지 않다. replay는 명시적인 MARKET_DATASET=replay-... 및 MARKET_ALLOW_REPLAY=true일 때만 허용하고 응답은 항상 sample이다.

## 로컬 통합 검증

서로 인접한 backend/market-data checkout을 사용한다. DATA 의존성이 설치된 Python으로 backend의 `tools/seed-pipeline-check.py`를 실행한다. 이 도구는 기존 DATA의 Tick/process_tick/cache 코드를 사용해 replay-api-integration namespace만 추가하고 000660의 해당 replay 캐시만 삭제해 DB 폴백을 재현한다. 실제 KIS 호출·live 데이터 삭제는 하지 않는다. 기본 비밀번호는 compose.pipeline.yaml의 공개 로컬 전용 값이며 다른 환경은 MYSQL_*로 주입한다.

그 뒤 PIPELINE_INTEGRATION=true 환경에서 `./mvnw.cmd -Dtest=PipelineIntegrationTests test`를 실행한다. 기본 unit/HTTP 검사는 외부 인프라 없이 동작하고 이 테스트는 기본 skip한다. 실제 KIS 장중 수집 검증과 구분한다.

다음은 backend 폴더에서 실행하는 Windows PowerShell 예다. Docker Desktop이 정상 실행 중이어야 하며,
인접한 market-data checkout의 `.venv`에 DATA 의존성이 설치되어 있어야 한다.

```powershell
$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-21.0.13.10002-hotspot'
docker compose -f ..\imhear-market-data\compose.pipeline.yaml up -d --wait mysql redis
..\imhear-market-data\.venv\Scripts\python.exe tools\seed-pipeline-check.py
$env:PIPELINE_INTEGRATION = 'true'
.\mvnw.cmd -B -ntp '-Dtest=PipelineIntegrationTests' test
Remove-Item Env:PIPELINE_INTEGRATION
```

위 명령이 모두 성공하면 같은 터미널에서 replay 데이터에 연결해 서버를 실행한다.
아래 비밀번호는 DATA의 로컬 Compose 전용 기본값이다.

```powershell
$env:MARKET_PIPELINE_ENABLED = 'true'
$env:MARKET_DATASET = 'replay-api-integration'
$env:MARKET_ALLOW_REPLAY = 'true'
$env:MARKET_DB_USER = 'market_data'
$env:MARKET_DB_PASSWORD = 'local-development-only'
.\mvnw.cmd spring-boot:run
```

Swagger에서 현재가는 `005930`(캐시), `000660`(DB 폴백)을 입력한다.
두 종목의 예제 현재가는 `120`이며 `status=sample`이다. 분봉은
`start=2026-12-03T00:00:00Z`, `end=2026-12-03T00:05:00Z`, `intervalMinutes=5`로 확인한다.
실제 시세를 확인할 때는 `MARKET_DATASET=live-paper`, `MARKET_ALLOW_REPLAY=false`로 바꾸고
DATA 수집·가공 Worker가 해당 종목을 저장하도록 실행한다. 미수집 종목은 404가 정상이다.

모바일 종목 상세는 별도 터미널에서 `cd ..\imhear-frontend`, `npm run dev` 후
`http://127.0.0.1:5173/stocks/005930`에서 확인한다. 기본 Vite 프록시는 Spring의 8080 포트를 사용한다.
문서 확인용 실행으로 돌아가려면 서버를 종료한 뒤 `MARKET_PIPELINE_ENABLED=false`로 실행한다.

## 실제 KIS REST 데이터로 로컬 실행

tick 데이터가 없는 종목·범위에 실제 조회 데이터를 제공하는 선택적 경로다.
먼저 DATA의 [REST Worker 실행 안내](../../imhear-market-data/docs/rest-market-snapshot.md)에 따라
MySQL·Redis를 실행하고 REST 테이블에 데이터를 저장한다. backend 폴더에서는:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-21.0.13.10002-hotspot'
.\mvnw.cmd -B -ntp verify
.\tools\start-pipeline-local.ps1
```

스크립트는 로컬 Compose 계정으로만 연결하고 `live-paper`, replay 비허용,
REST 폴백을 설정한다. 실행 전후 터미널 환경 변수를 복원하며 운영 자격 증명을 읽지 않는다.
기존 8080 서버를 종료한 후 실행한다. 프런트엔드는 별도 터미널에서 `npm run dev`로 실행한다.

REST 폴백의 계약 확장:

- 현재가 `source=kis-rest-price`, `asOf=null`, `status=unverified`, `sample=false`.
  정확한 체결 시각이 없어 신선도를 판정하지 않는다. `receivedAt`을 체결 시각으로 대체하지 않는다.
- 새 `chartAsOf`는 차트 조회 범위의 기준이다. tick 응답에서는 기존 `asOf`와 같고,
  REST에서는 최근 분봉 시작 시각 또는 null이다. 현재가의 체결 시각을 뜻하지 않는다.
- 분봉 `source=kis-rest-minute`은 제공자가 반환한 0 거래량을 허용한다.
  누락 봉을 생성하지 않고 tick 봉과 합치지 않는다. tick 행이 있으면 해당 행을 우선하며,
  지연됐다는 이유만으로 REST로 전환하지 않는다.
- 기존 v1 tick 응답의 값은 유지된다. source·status 허용값과 asOf null 허용이 확장되므로
  frontend #16의 검증기·표시·낭독 변경을 함께 적용해야 한다.

Swagger 종목 코드 `005930`, `000660`으로 확인한다. 2026-12-05 확인된 분봉 예제 범위는
`2026-12-04T00:00:00Z`~`2026-12-04T07:00:00Z`, 간격 1분이다.
이 예제 시각은 이후에도 최신 범위를 보장하지 않는다. 실제 응답 `chartAsOf`를 참고한다.


## 키움 조회와 DB 복구 스냅샷 (#16)

`MARKET_DATASET=live-kiwoom-paper` 또는 `live-kiwoom-real`을 설정한다.
KIS의 `live-paper`/`live-real`과 기존 기본값은 유지한다. `replay-kiwoom-*`는
`MARKET_ALLOW_REPLAY=true`가 필요하고 `sample=true`로 반환된다.
키움용 API 키는 BE에 필요하지 않으며 DATA에서만 사용한다.

| 원천 | 현재가 source | 분봉 source |
| --- | --- | --- |
| KIS 체결 / REST | kis-ticks / kis-rest-price | kis-ticks / kis-rest-minute |
| 키움 체결 / REST | kiwoom-ticks / kiwoom-rest-price | kiwoom-ticks / kiwoom-rest-minute |

Tick payload에 source가 없는 것은 DATA v1 계약이며 dataset으로 판별한다.
명시된 source가 다른 제공자이면 503으로 거부한다. 빈 분봉 목록도 dataset의 체결 출처를 반환한다.
REST 보완을 사용하려면 `MARKET_REST_FALLBACK_ENABLED=true`와 `market_rest_quotes`/`market_rest_bars` SELECT 권한이 필요하다.
기존처럼 Tick 데이터가 있으면 우선하며, 서로 다른 원천의 봉을 합산하지 않는다.

### 추가 응답 필드와 호환성

기존 quote 필드는 유지하고 nullable 필드 두 개를 추가한다(`schemaVersion=1`).

| 필드 | 체결 현재가 | REST 현재가 |
| --- | --- | --- |
| eventId | 기존 원천 Tick ID 유지 | 기존 REST 스냅샷 ID 유지 |
| sourceEventId | 원천 Tick ID, eventId와 같음 | null |
| orderKey | UTC 체결시각 20자리 + 누적량 16자리 문자열 | null |
| asOf | 실제 체결 시각 | null |
| receivedAt | DATA 수신 시각 | DATA 조회 수신 시각 |
| status | fresh/stale/future/sample | unverified |

`orderKey`는 같은 dataset·symbol 안에서 문자열로 비교한다. number로 변환하지 않는다.
예: `202612070000010000000000000000000103`.
키움 Tick에는 누적량이 필수이며 1~10^15, 시각은 마이크로초 정밀도다.
누적량이 없는 기존 KIS payload는 호환을 위해 orderKey=null로 반환한다.
그 값으로 이벤트 순서를 비교할 수 있다고 가정하지 않는다.

DATA `quote.updated.eventId`는 **파생 이벤트 ID**여서 이 HTTP eventId와 다르다.
연결 시 `quote.updated.data.sourceEventId`를 HTTP sourceEventId와 비교한다.
원천 asOf/receivedAt을 요청 시각으로 바꾸지 않으며 REST chartAsOf는 마지막 관측 분의 시각이다.
키움 REST 분봉의 version은 양의 정수(long 범위)이며 변경 내용에서 유도된 값이다.
버전이 증가한다고 가정하지 않고 기존 불투명 revision 생성에만 사용한다. REST 거래량 0은 유지한다.

### DB 스냅샷

`GET /api/v1/quotes/005930/snapshot`

일반 현재가와 같은 응답 형식이며 Redis를 전혀 읽지 않고 MySQL을 조회한다.
`processing_latest` 1회 조회, Tick이 없고 REST 보완이 켜져 있으면 `market_rest_quotes`를 추가 조회한다.
현재가 DB 조회 장애·잘못된 payload는 503이며 캐시로 대체하지 않는다. 없음은 404, 잘못된 종목코드는 400이다.
기존 `{code,message}` 오류 계약과 `Cache-Control: no-store`를 유지한다.

후속 SSE는 구독 준비 → 이벤트 버퍼링 → DB 스냅샷 조회 → orderKey 비교 순서로 연결한다.
스냅샷 이후 도착한 이벤트도 비교해야 하므로 이 API만으로 실시간 동기화가 완성되지는 않는다.
REST만 있는 스냅샷은 표시 보완용이며, orderKey가 있는 기존 화면 상태를 덮는 근거가 아니다.

배포 순서: BE의 추가 필드·새 source 지원 → FE의 키움 source/nullable 순서 필드 대응 및 대상 dataset 전환.
현재 FE의 KIS 전용 검증은 별도 수정이 필요하다. 이 PR은 Kafka 소비·SSE·FE 연결을 구현하지 않는다.

### 로컬 통합 검증

ImHear/BE와 ImHear/DATA 배치 기준이다. DATA의 로컬 MySQL·Redis를 기동한 후:

```sh
# API 키 없이 전용 replay 데이터만 생성한다. 기존 live 데이터는 수정하지 않는다.
PYTHONPATH=../DATA/src ../DATA/.venv/bin/python tools/seed-kiwoom-api-check.py
PIPELINE_INTEGRATION=true ./mvnw -B -ntp verify
```

픽스처는 DATA의 process_tick/put_quote를 사용한다. 키움 전용 데이터셋 `replay-kiwoom-be16`에서
Redis=90, MySQL=120을 만들어 일반 조회와 복구 스냅샷의 차이를 확인한다.
기존 KIS 통합 테스트용 `replay-api-integration`도 준비한다. 외부 증권사 API는 호출하지 않는다.

## 후속 오류 분리 정의

[Market 예외 정의](market-errors.md)에 입력·원천 조회·데이터 정합성·SSE의 구체 오류를 정리했다.
현재는 enum과 HTTP 매핑 정의만 추가했으며, 이 문서의 기존 응답 코드·body·폴백·재연결 동작은 변경하지 않는다.

## 국내 종목 순위 기준 시각 (#61)

`GET /api/v1/market/ranking`은 원천 조회 시 각 종목의 체결 시각을 한국 시간으로 환산한다.
누적 거래량과 거래대금을 비교할 수 있도록 여섯 종목의 날짜가 모두 같아야 한다.
날짜가 섞이거나 다음 날짜, 60초 초과 미래, 7일 초과 과거가 포함되면 전체 조회를 실패 처리한다.
현재가는 1~12자리 양의 정수 문자열로 제한한다.

행별 `status`는 조회 시점에 계산한다. 같은 날 현재가 허용 시간(기본 30초) 이내면
`fresh`, 이전 날짜 또는 허용 시간 초과면 `stale`, 허용 범위 안의 미래 시각은 `future`다.
장 마감·휴장·거래정지 사유를 시각만으로 추정하지 않는다. 모든 종목의 날짜가 같으면
마지막 체결 시각과 상태를 제공하고 누락된 종목의 거래량을 0으로 채우지 않는다.

## 과거 분봉 통합 조회 (#68)

DATA #59의 REST 테이블 초기화와 SELECT 권한, FE #96의 응답 호환 배포 이후
`MARKET_MINUTE_HISTORY_ENABLED=true`를 적용한다. 기본값은 false이고 현재가 REST 폴백과 독립적이다.
실시간 키움 데이터셋의 동일 분에는 체결 봉만 사용한다. REST는 비어 있는 분에만 사용한다.
동일 분 일부 체결만 수집한 경우의 부족분은 추정하지 않는다.

`GET /api/v1/bars/{symbol}`은 시작 포함, 끝 제외, 최대 7일이다. 응답과 개별 봉의
`source`는 단일 출처 또는 `kiwoom-mixed`이며 `observedMinutes`는 중복 없는 실제 관측 분 수다.
`gapBefore`는 첫 봉·연속 분이면 none, 제공 이력의 19시 59분에서 직전 거래일 정보로 확인된
다음 거래일 09시로 이어지는 경계는 closed, 그 외 불연속은 unknown이다.
이를 모든 종목의 개장·폐장 시간으로 일반화하지 않는다. 부분 봉은 observedMinutes로 확인한다.
이력 완전성은 unknown을 유지한다.
