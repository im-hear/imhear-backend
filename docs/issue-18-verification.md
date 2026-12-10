# #18 종목 현재가 SSE 작업·검증 기록

2026-12-10, Java 21 / Spring Boot 4.0.10 / Spring Framework 7.0.11 / macOS arm64.
기준은 #17 `a0d79e6`, 보존 브랜치 `base/#18-from-17`.
작업 브랜치 `feat/#18-quote-sse`. #17은 변경/병합하지 않았다.

## 구현

- 종목별 GET stream, snapshot/quote.updated/stream.error 및 ProblemDetail.
- 구독 후 DATA DB snapshot, 초기 버퍼와 증가 orderKey 비교, 재연결 최신 상태 복구.
- #17 영구 Outbox polling 및 exact-id 완료 처리. MySQL 세션 lock으로 단일 gateway 강제.
- 연결/버퍼/worker 상한, heartbeat, 최대 수명, socket 쓰기 지연 구독 해제.
- 기본 비활성, 단일 gateway 배포·FE 사용·운영 관측·squash rebase 문서.

## 테스트 경계

| 범위 | 검증 |
| --- | --- |
| Hub | 초기화 중 이벤트, 오래된 snapshot 이후 새 이벤트, 역순/중복, 다른 종목, 동일 순서 충돌, overflow/종료 |
| 실제 HTTP | 초기 snapshot과 후속 이벤트 즉시 수신, heartbeat, stream.error, Last-Event-ID와 무관한 새 snapshot, 400/404/429/503 |
| 느린 writer | 소켓 쓰기를 막은 상태에서 watchdog 구독 해제, 실제 종료 전 capacity 유지, 종료 후 회복 |
| snapshot | 실제 MarketService를 통해 Redis를 건너뛰고 DB 읽기, 실패 시 구독 정리; 기존 실제 MySQL/Redis 지연 복구 테스트 유지 |
| 실제 MySQL | dispatcher lock 중복 거절/재획득, 정확한 Outbox id 완료, 먼저 발급되고 늦게 커밋된 id가 재조회됨 |
| dispatcher | enqueue 후 완료, 재조회 중복 억제, DB 장애 시 기존 연결 종료 |
| 기존 기능 | Kafka DB 확정→offset, 중복/역순/충돌/재시작·저장소 실패, KIS/키움 조회 호환 |

실제 HTTP 테스트는 시세/dispatcher 경계를 대역으로 제어하며 MySQL·Kafka 통합은 별도 테스트다.
실제 키움 수신→SSE 브라우저 화면의 전체 연결, 프록시/LB, 운영 유입량은 이번 검증에 포함하지 않았다.

## 트러블슈팅: 연결은 되지만 실시간 이벤트가 끝에 몰려오는 현상

1. HTTP 테스트에서 snapshot을 받고 새 이벤트를 publish했지만 quote.updated가 오지 않았다.
2. heartbeat와 데이터 순서를 허용해도 재현됐다. 응답 수신 시점과 hub subscriber 수를 기록했다.
3. 응답 수신까지 2143ms, 그 시점 subscriber=0. 테스트의 스트림 수명 2000ms가 끝난 뒤 응답이 나온 것이다.
4. 실제 사용 중인 Spring 7.0.11 class를 확인했다. ServletServerHttpResponse.getBody()가 기본적으로
   `StreamUtils.nonFlushing`을 반환한다. 7.0.6부터 body.flush는 네트워크 flush를 하지 않는다.
5. 전역 Spring 속성을 바꾸지 않고 SSE callback에서 servlet output stream을 사용해 프레임마다 flush했다.
6. 실제 HTTP 연결이 살아 있을 때 snapshot을 받고, 이후 publish한 quote.updated를 받는 회귀 테스트가 통과했다.
   단위 테스트나 종료 후 전체 body 비교만으로는 잡히지 않는 문제였다.

근거: [공식 ServletServerHttpResponse API](https://docs.spring.io/spring-framework/docs/current/javadoc-api/org/springframework/http/server/ServletServerHttpResponse.html).

기타: 첫 Maven 실행은 sandbox의 ~/.m2 lock 파일 쓰기 제한으로 실패해 테스트 권한으로 재실행했다.
Dispatcher 테스트는 처음에 DATA replay fixture와 live dataset 설정이 달라 거절됐고, fixture 계약에 맞췄다.

## 성능

기존 #17 Consumer SQL/offset 경로를 바꾸지 않았다. 추가 비용은 Outbox pending 조회·행별 완료 UPDATE와
연결별 큐 fanout, 최대 연결 수만큼의 MVC async worker다. lock 확인용 DB 연결1개를 pool에서 유지한다.
SSE 신규 경로라 이전 SSE 수치는 없다. 목표는 유한 큐/worker와 느린 구독자의 분리이며 운영 SLA는 미정이다.

`QuoteStreamPerformanceTests`: 동일 종목 100명+읽지 않는 구독자1명, 200건 warmup 후1000건,
3회 반복. 이벤트마다 정상 구독자 큐를 비우는 조건, publish/enqueue 구간만 측정한다.

| 실행 | p50 | p95 | 정상 큐 최대 | 오류 | 느린 구독자 |
| --- | --- | --- | --- | --- | --- |
| 1 | 0.015ms | 0.018ms | 1 | 0 | overflow로 종료 |
| 2 | 0.012ms | 0.012ms | 1 | 0 | overflow로 종료 |
| 3 | 0.012ms | 0.012ms | 1 | 0 | overflow로 종료 |

전체 Kafka/DB/HTTP/브라우저 지연·최대 처리량 수치가 아니다. CPU/heap 부하 프로파일은 미실행.
socket stall 별도 테스트에서 구독0/admission1을 유지하고 writer 종료 후 admission0으로 회복했다.
운영 전에 실제 이벤트 유입률, consumer lag, Outbox 잔량, gateway 연결 수, UI asOf 지연을 함께 측정한다.
