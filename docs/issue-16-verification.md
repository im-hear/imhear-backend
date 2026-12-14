# BE #16 구현·검증 기록

날짜: 2026-12-09 (KST)
브랜치: `feat/#16-kiwoom-market-api`
기준: 원격 develop `e5ffa18`에서 생성. 관련 DATA #33.

## 구현

- 기존 시세 읽기 어댑터를 유지하며 키움 live/replay dataset·출처를 지원한다.
- 키움 REST의 null 체결 시각, 0 거래량, long 정수 version을 그대로 처리한다.
- quote에 sourceEventId/orderKey를 추가하고 `/api/v1/quotes/{symbol}/snapshot`을 제공한다.
- 스냅샷은 DB를 읽으며 Redis로 복구 성공을 가장하지 않는다. 선택적 REST 보완은 순서 필드 null이다.
- 기존 KIS API·오류 코드·기본 설정을 유지한다. 테이블 변경·새 라이브러리·증권사 직접 호출은 없다.
- Swagger, 환경 예제, 제공자·소비자 필드 및 배포 순서를 문서화했다.

## 기능 검증

```sh
PYTHONPATH=../DATA/src ../DATA/.venv/bin/python tools/seed-kiwoom-api-check.py
PIPELINE_INTEGRATION=true ./mvnw -B -ntp -Dmarket.benchmark=true spotless:apply verify
```

Java 21.0.13.1, macOS arm64, 로컬 MySQL 8.4·Redis 7.2 사용.
**34 tests, failures=0, errors=0, skipped=0. Spotless와 실행 JAR 패키징 통과.**
34개에는 선택 실행하는 성능 측정 2개가 포함된다. 일반 verify에서는 외부 저장소/성능 옵션에 따른 skip이 있다.

- 구현 전 키움 출처 오표기·분봉 거부·스냅샷 부재·누적량 검증 부재를 7개 실패로 재현.
- 키움 live 설정이 기존 설정 검증에서 거부되는 것을 확인한 뒤 지원 추가.
- 실제 DATA 함수로 생성한 Tick/REST 픽스처와 HTTP 응답을 비교.
- 실제 MySQL/Redis: 키움 캐시 90, DB 120에서 일반 조회=90, 스냅샷=120 확인.
- 캐시 없는 종목 DB fallback 및 KIS/키움 5분봉 OHLC·거래량 검증.
- DB 장애/없음/잘못된 코드, 마이크로초·오프셋 정규화, 잘못된 누적량·다른 제공자 거부, 내부 오류 비노출 확인.
- OpenAPI nullable type 표현은 string/null 배열이다. 초기 테스트의 단일 문자열 가정을 수정했다.

테스트 실행 시 Byte Buddy 동적 agent 경고와 macOS Netty native DNS resolver 누락 경고가 있었다.
로컬 IP 기반 통합 검증에는 실패가 없었으며 의존성 변경은 이번 범위에 넣지 않았다.

## 구조·예외처리

Controller → MarketService → PipelineStore/JdbcTemplate 경계를 유지한다.
DATA 소유 테이블은 읽기 전용이며 migration은 추가하지 않는다.
기존 `{code,message}` 소비 계약을 유지하고 신규 스냅샷도 같은 400/404/503을 쓴다.
변경한 예외 번역 경로는 cause를 보존하되 공개 응답에 SQL·호스트·원문을 노출하지 않는다.
별도 재시도를 추가하지 않았고 DB/Redis 기존 timeout·pool 상한을 유지한다.

## 성능

기존 조회와 분봉 집계의 변경 전후는 `MarketPerformanceTests` 단독 실행으로 비교한다.
기준 develop을 임시 사본으로 추출해 같은 벤치마크 클래스를 적용했다.
단일 스레드, 동일 합성 KIS Tick(누적량 포함)/1,440개 분봉, 3라운드.
현재가는 매 라운드 2,000회 워밍업·10,000회 측정, 봉은 30회 워밍업·100회 측정.
외부 I/O 없는 서비스 측정이며 HTTP/DB 성능이나 운영 처리량을 의미하지 않는다.

```sh
./mvnw -B -ntp -Dmarket.benchmark=true -Dtest=MarketPerformanceTests test
```

단독 측정 결과(ms, 라운드 1/2/3):

| 경로·지표 | develop e5ffa18 | #16 변경 후 |
| --- | --- | --- |
| 현재가 p50 | 0.020 / 0.007 / 0.006 | 0.021 / 0.011 / 0.008 |
| 현재가 p95 | 0.056 / 0.016 / 0.012 | 0.078 / 0.021 / 0.013 |
| 1,440개 분봉 p50 | 27.420 / 19.557 / 18.614 | 19.920 / 17.408 / 17.251 |
| 1,440개 분봉 p95 | 48.050 / 38.128 / 23.380 | 85.866 / 28.938 / 21.221 |

현재가에는 출처 검증·순서 키 생성 비용이 추가됐다. 마지막 라운드 p50 차이는 +0.002ms다.
첫 라운드 분봉 p95는 커졌지만 후속 두 라운드에서 같은 증가가 지속되지 않았다.
JIT/GC 및 로컬 부하 편차가 있으므로 이 측정으로 성능 개선이나 안정적인 회귀율을 주장하지 않는다.

스냅샷은 실제 로컬 MySQL + MockMvc로 30회 워밍업·200회 순차 요청을 측정했다.
p50=22.031ms, p95=417.096ms, 오류=0. HTTP 네트워크·동시 부하를 포함하지 않는다.
설계 목표는 Redis 0회, processing_latest 1회(REST fallback이면 추가 1회)이며 서비스 코드와 통합 테스트로 확인했다.
실제 `EXPLAIN`은 PRIMARY / const / rows=1이다. 새 SQL이나 N+1은 없다.
로컬 지연 편차가 크고 합의된 운영 예산이 없어 운영 성능 통과를 선언하지 않는다.
운영 배포 전 독립된 환경에서 동시 부하·p95·CPU/메모리 측정이 필요하다.

## 검증 범위 밖

- 이번 BE 작업에서 실제 키움 서버에 새로 접속해 수신하지 않았다. 합성 DATA 계약 및 로컬 저장소를 검증했다.
- Kafka Consumer·SSE·재연결 이벤트 버퍼링·FE 갱신은 후속 이슈다.
- 실제 배포·원격 CI·운영 부하 검증은 수행하지 않았다.
