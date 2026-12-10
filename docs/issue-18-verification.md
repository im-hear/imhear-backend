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

## 독립 리뷰 후 수정

1. **lock 확인과 ACK 사이의 세션 유실**: 기존 확인 직후 lock 세션을 KILL하고 새 gateway가 lock을
   획득해도 이전 gateway의 별도 pool ACK가 성공하는 RED를 재현했다. ACK를 lock 소유 세션으로 옮기고
   UPDATE 안에서도 소유권을 비교한다. 이전 ACK 실패·행 보존·새 gateway ACK 성공을 실제 MySQL로 검증했다.
2. **첫 프레임 전 종료**: snapshot 조회 후 writer 실행 전 overflow가 나면 빈200이던 RED를 재현했다.
   아직 전송하지 않았다면 원래 실패 코드의503 ProblemDetail로 응답하고 구독을 정리한다.
3. **worker 포화**: admission 슬롯 반환과 worker 종료 사이 요청이500이 되던 RED를 재현했다.
   실행기 거절을429 STREAM_CAPACITY로 매핑하고 신규 세션을 즉시 정리한다.

세 회귀 테스트의 RED: 실패3/3. 수정 후 관련 suite21/21 통과.
리뷰에서 남긴 운영 프록시의 소켓 해제 시간과 실부하 검증은 운영 전 검증 범위로 유지한다.
공개/운영 배포 검증 완료로 해석하지 않는다.

## 최종 결과

```sh
PIPELINE_INTEGRATION=true JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-21.jdk/Contents/Home \
  ./mvnw -B -ntp -Dmarket.benchmark=true verify
```

**74개 테스트, 실패0·오류0·건너뜀0, Spotless와 실행 JAR 패키징 성공.**
최종 실행 로그 `/tmp/be18-final.log` (로컬 임시 파일).
최종 fanout 반복 p50 0.011ms, p95 0.012~0.014ms. 앞선 측정과 동일하게 네트워크 제외이며
성능 개선/운영 처리량을 주장하지 않는다.

### 이슈 할 일 대응

- [x] 종목 SSE 엔드포인트와 snapshot/update/error 계약 — QuoteStreamController, quote-sse.md
- [x] 구독 준비 후 DB snapshot과 버퍼 orderKey 비교 — QuoteStreamHubTests, QuoteStreamSnapshotTests
- [x] 해당 종목의 새 이벤트만 전달 — Hub 필터링 및 dispatcher 테스트
- [x] 재연결 최신 상태 복구·중복/역순 방지 — Hub/HTTP Last-Event-ID 테스트
- [x] heartbeat·종료 정리·버퍼 상한·느린 클라이언트 — HTTP/Service/성능 테스트
- [x] 인스턴스 소비·전달 구성 문서화 — 단일 gateway, 실제 MySQL lock/fencing 검증
- [x] 초기화 중 도착·재연결·Redis 지연·구독 해제 — 관련 테스트 및 기존 저장소 통합 회귀
- [x] FE 예시와 로컬 검증 절차 — quote-sse.md

체크는 구현과 명시된 로컬 검증 범위 기준이다. 실제 FE 화면 연결, 키움 라이브→화면 전체 검증,
운영 프록시·부하 테스트는 후속 작업이다. push·PR 생성·develop 병합은 수행하지 않았다.
