# 파이프라인 시세 읽기 API v1

연결 이슈: #5, im-hear/imhear-frontend#16. KIS 원천을 직접 재조회하거나 계좌·주문을 실행하지 않는다.
DATA의 `processing_latest` / `processing_bars` 및 Redis hash payload를 소비한다. 테이블 마이그레이션·쓰기·캐시 복구는 DATA 소유다.

## HTTP 계약

로컬 Swagger UI는 `http://127.0.0.1:8080/swagger-ui/index.html`, OpenAPI는 `/v3/api-docs`다.
현재가·분봉 파라미터 예제와 400/404/503 응답을 제공한다. Spring Boot 4.0 호환 계열인
springdoc 3.0.3을 사용한다([공식 호환표](https://springdoc.org/#what-is-the-compatibility-matrix-of-springdoc-openapi-with-spring-boot)).
`local` 프로필에서만 기본 활성화하고, `API_DOCS_ENABLED`로 명시적으로 변경할 수 있다.

- `GET /api/v1/quotes/{symbol}`: 6자리 종목 코드. `schemaVersion=1`, 서버 설정 dataset, symbol, price(양의 정수 원화 문자열), currency=KRW, 원천 eventTime인 asOf, receivedAt, eventId, source=kis-ticks, status, sample, coverage=unknown, maxAgeSeconds, policyVersion=provisional-v1, previousClose=null.
- status는 fresh/stale/future/sample. 기본 30초는 DATA의 임시 표시 정책을 맞춘 설정값이며 장 운영 상태·주문 허가가 아니다. 휴장·장외를 임의로 추론하지 않는다. 이전 종가·등락은 원천 계약이 없어 생성하지 않는다.
- `GET /api/v1/bars/{symbol}?start=2026-12-03T00:00:00Z&end=2026-12-03T01:00:00Z&intervalMinutes=5`: offset 포함 시각, [start,end), 최대 7일, 1/5/15/30/60분. 양 끝은 UTC 간격 경계에 맞춘다.
- 분봉 응답: schemaVersion/dataset/symbol/start/end/intervalMinutes/source/coverage/sample/bars. 각 봉은 start/intervalSeconds, open/high/low/close(원화 문자열), volume(정수), revision(불투명 문자열), observedMinutes, source/status=provisional/coverage=unknown.
- 빈 봉을 생성하지 않는다. 빈 범위는 bars=[]이며 미수집·거래 없음·완전한 이력을 구분할 근거가 없다는 안내를 제공한다. 마지막 관측 분을 확정 봉으로 표시하지 않는다.
- revision은 구성 분봉 start/version의 SHA-256이다. Python CLI revision과 동일 알고리즘/값을 보장하지 않으며 값의 대소로 순서를 비교하지 않는다. 같은 API의 이전 revision과 달라졌는지만 비교한다.
- 읽기 API는 `Cache-Control: no-store`. dataset은 요청 파라미터로 받지 않는다.

## 실패

400 INVALID_MARKET_QUERY: 잘못된 코드·간격·범위·시각. 404 QUOTE_NOT_FOUND: 원천 조회 성공이나 시세 없음. 503 MARKET_UNAVAILABLE: 미연결/저장소 장애/손상된 payload. 오류는 code/message만 반환하며 내부 예외/설정을 노출하지 않는다.

캐시 없음/장애/잘못된 종목·payload는 DB로 폴백한다. stale 캐시는 DB에서 갱신을 시도하되 DB 장애 시 원천 시각을 보존한 stale 값만 제공한다. 실패를 0원·fixture·현재 시각으로 대체하지 않는다. API에는 거래 허용 플래그가 없다.

## 범위

이번 기능은 공개 시장 시세 조회다. 원천 이용 범위·공개 배포 정책은 출시 전 확인한다. 계좌 접근/인증·주문·뉴스·과거 일봉 병합은 후속이다. frontend의 다른 페이지가 예시인 상태와 종목 상세의 연결 상태를 명확히 구분한다.

## 실행과 연결

기존 market-data의 compose.pipeline.yaml로 MySQL·Redis를 기동하고 DATA의 마이그레이션/수집/가공 Worker를 실행한다. 서버는 스키마를 생성/수정하지 않는다. DB 계정에는 processing_latest, processing_bars의 SELECT만 부여하는 것을 배포 기준으로 한다.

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
