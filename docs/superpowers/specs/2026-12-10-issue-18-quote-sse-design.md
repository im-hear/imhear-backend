# #18 종목 현재가 SSE 설계

사용자가 제시한 #18 범위를 구현한다. #17 기반 `feat/#18-quote-sse`, 기준은
`base/#18-from-17`이다. #17 squash merge 후 이 기준 이후 커밋만 develop에 rebase한다.

## 계약과 선택

- GET `/api/v1/quotes/{symbol}/stream`, 기본 비활성. 공개 시세 전용이며 개인 알림과 분리한다.
- `snapshot`, `quote.updated`는 동일한 시세 DTO(원천 시각, 출처, 상태, sourceEventId,
  orderKey 포함)를 전달한다. SSE id는 orderKey이며 envelope eventId와 구분한다.
- Last-Event-ID는 재생 커서가 아니다. 매 연결 DB 스냅샷으로 복구한다. FE는 기존 orderKey보다
  작거나 같은 데이터를 무시한다. 모든 중간 체결 전달을 보장하지 않는다.
- 구독을 먼저 등록하고 DB snapshot을 읽는다. snapshot이 첫 데이터이며, 이후 버퍼에서
  snapshot보다 큰 orderKey만 전달한다. REST/null orderKey는 스트림 초기화 불가(503).
- HTTP 시작 전 실패는 ProblemDetail, 시작 후는 `stream.error` + 종료. 원문 예외는 비공개.

## 전달과 배포

Kafka 그룹을 인스턴스별로 복제하는 방법은 공유 seen/outbox 때문에 fanout을 보장하지 못한다.
Redis pub/sub 도입은 추가 전달/복구 경계를 만든다. 이번에는 #17 영구 Outbox를 단일 SSE
gateway가 polling하고 연결별 메모리 큐로 전달하는 방식을 선택한다.
동일 BE 이벤트 DB에 MySQL 세션 advisory lock을 잡아 dispatcher 중복 실행을 막는다.
Kafka consumer들은 같은 그룹/DB를 사용하며 SSE URL은 단일 gateway로 라우팅한다.
gateway는 Kafka consumer와 같은 앱에서 시작하며 나머지 인스턴스는 SSE를 끈다.
Outbox는 enqueue 후 정확한 id를 완료 처리한다. 실패 후 중복은 orderKey로 걸러낸다.
자동 증가 id를 high-water cursor로 사용하지 않는다. DB/lock 장애 시 기존 스트림을 닫는다.

## 자원과 실패

Spring MVC StreamingResponseBody를 사용해 실제 응답 시작 후에만 쓰기 루프를 실행한다.
연결당 bounded queue 128, 최대 128 연결, heartbeat 15초, 최대 수명 5분.
쓰기 실행기는 최대 128 threads/대기 큐 0. 느린 write 중에도 dispatcher는 대기하지 않는다.
버퍼 초과/쓰기 10초 초과 시 구독 해제 및 복구 요청; 이미 막힌 socket write는 servlet timeout과
컨테이너/프록시 timeout으로 종료한다. writer 종료 전 admission slot을 재사용하지 않는다.
느린 연결이 전체 메모리/thread 수를 무한 증가시키지 못하도록 한다.

## 검증

순수 동기화/순서/충돌/버퍼/종료 테스트, 실제 HTTP 스트림과 오류 계약 테스트,
실제 MySQL Outbox 완료/재시도/단일 dispatcher lock 테스트. 기존 Redis 지연 snapshot 회귀 유지.
fanout 측정은 100 구독자×1000 이벤트, p50/p95 enqueue 지연·오류·최대 큐 크기 기록.
목표는 새 경로의 유한 메모리/느린 연결 격리이며 수치 SLA는 운영 측정 후 합의한다.
