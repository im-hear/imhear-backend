# 파이프라인 시세 읽기 API v1

연결 이슈: #5, im-hear/imhear-frontend#16. KIS 원천을 직접 재조회하거나 계좌·주문을 실행하지 않는다.
DATA의 `processing_latest` / `processing_bars` 및 Redis hash payload를 소비한다. 테이블 마이그레이션·쓰기·캐시 복구는 DATA 소유다.

## HTTP 계약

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
