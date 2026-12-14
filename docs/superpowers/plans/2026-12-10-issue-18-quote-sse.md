# #18 실행 계획

Spec: docs/superpowers/specs/2026-12-10-issue-18-quote-sse-design.md
Global constraints: #17 커밋 보존, DATA 쓰기 금지, 기본 비활성, 시각/정렬 보존, 비밀 비노출.

## Task 1: 동기화와 연결 상태
- Interfaces: stream/QuoteStreamHub, StreamQuote, Session. 구독→snapshot→증가 orderKey.
- RED: 초기화 중 새 이벤트, 오래된 이벤트, 동일 순서 충돌, 다른 종목, overflow/close 테스트.
- GREEN: bounded queue와 구독 상태 구현. HTTP/network I/O를 hub 잠금 안에서 하지 않는다.
- Verify: `./mvnw -B -ntp -Dtest=QuoteStreamHubTests spotless:apply test` → failures 0.
- Commit: [Feat] #18: 현재가 스트림 초기 동기화와 연결별 순서 보장

## Task 2: 영구 Outbox 전달
- Interfaces: QuoteEventStore dispatcher lock + acknowledgeDelivery; QuoteOutboxDispatcher → Hub.
- RED: lock 중복 거절, enqueue 뒤 ack, DB 실패 시 fail-close, 재전송 중복 테스트.
- GREEN: 단일 poller/정확한 id ack, 상태 관측과 안전한 종료.
- Verify: integration flag + QuoteEventStoreIntegrationTests/QuoteOutboxDispatcherTests → failures 0.
- Commit: [Feat] #18: 단일 Outbox 전달과 장애 복구 연결

## Task 3: HTTP 스트림
- Interfaces: GET stream, snapshot provider MarketService, validated settings, lifecycle interceptor.
- RED: 실제 HTTP snapshot/update/heartbeat/종료 및 400/404/503/429 계약.
- GREEN: bounded async executor, 안전한 ProblemDetail, callback cleanup, metrics.
- Verify: QuoteStreamHttpTests + 전체 verify → failures 0.
- Commit: [Feat] #18: 종목 SSE API와 연결 수명 및 오류 계약

## Task 4: 문서와 최종 검증
- FE 예시, 운영 구성, flag, 재연결, squash rebase 명령 문서화.
- fanout 성능 + 전체 실제 저장소/메시징 테스트, 독립 리뷰 및 결함 회귀 검증.
- Commit: [Docs] #18: SSE 연동과 배포 및 검증 기록

## Review Focus
- 구독과 snapshot 사이 race 및 DATA snapshot이 BE projection보다 앞선 경우.
- socket write가 막혔을 때 executor/queue/admission 자원 상한.
- dispatcher lock 유실·ack 실패·동일 orderKey 충돌과 인스턴스 오배치.
- 시작 전/후 오류 구분, REST unverified 자료의 잘못된 실시간 전환.

## 완료 기록

2026-12-10 Task1~4 완료. 독립 리뷰 3건을 회귀 테스트 RED→GREEN으로 수정.
전체 실제 저장소/메시징 및 HTTP·성능 포함74개 통과. 상세: ../../issue-18-verification.md.
