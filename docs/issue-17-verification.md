# BE #17 작업·검증 기록

2026-12-09 KST. `feat/#17-quote-event-consumer`는 #16의 `1d489d1`에서 분기했다.
`base/#17-from-16`을 유지한다. #16 merge 후 #17 커밋만 rebase --onto로 옮길 수 있다.

## 작업 기록

1. DATA quote.updated 예시 기반 검증/정규화/타입 분기. 최초 테스트에서 미구현 타입 컴파일 실패 확인 후 구현.
2. 별도 BE MySQL schema에 Flyway migration과 최신가·seen·quarantine·delivery outbox transaction 구현.
3. Spring Kafka RECORD ack + 동기 offset commit, DB 실패 재시도, 기본 disabled 설정과 계측 연결.
4. 실제 Kafka/MySQL 통합, 성능 측정, 실행·재처리·SSE 연결 계약 기록.

## 확인한 실패와 복구

- Redis나 DATA 원천 테이블을 쓰지 않는다. Kafka 입력 적용/중복 상태/Outbox가 같은 DB transaction이다.
- 같은 eventId의 동일 내용은 DUPLICATE, 다른 내용은 EVENT_ID_COLLISION 격리.
- 작은 orderKey는 최신가를 바꾸지 않고 STALE 기록. 동일 순서·다른 원천은 ORDER_KEY_COLLISION 격리.
- MySQL Outbox 테이블을 테스트 schema에서 일시 rename하여 쓰기를 실패시킨 뒤 latest/seen rollback과 재처리 성공 확인.
- 동시 최초 이벤트와 중복 4건을 병렬 처리해 최신 순서가 유지되는지 확인.
- Kafka listener가 DB commit 직후 예외를 내는 상황을 만들어 재전달에도 outbox가 1건인지 확인.
- Consumer/store를 닫고 다시 생성한 뒤 중복을 보내 영구 상태로 멱등성을 유지하는지 확인.
- 실제 Kafka 소비 중 seen 테이블을 테스트 schema에서 일시 rename: FAILED 2회 이상/offset 0 확인,
  테이블 복구 후 동일 메시지 적용 및 offset 1 확인.
- 미지원/잘못된 payload와 known bar/alert 타입은 latest를 건드리지 않고 내구성 격리 후 offset 진행.

새 라이브러리는 Boot BOM 관리 Spring Kafka 4.0.9·Kafka client 4.1.2·Flyway 11.14.1이다.
로컬 Kafka 3.9.1/MySQL 8.4와 호환 실행 확인. Kafka dependency 추가만으로 기존 API 앱에 Consumer가 켜지지 않는 것을 테스트했다.

## 검증 명령

```sh
# 기존 #16의 replay 픽스처가 없을 때 먼저 준비한다.
PYTHONPATH=../DATA/src ../DATA/.venv/bin/python tools/seed-kiwoom-api-check.py
PIPELINE_INTEGRATION=true ./mvnw -B -ntp -Dmarket.benchmark=true spotless:apply verify
```

통합 테스트는 전용 랜덤 schema/topic만 생성·삭제한다. 실제 키움·사용자 주문·운영 Kafka를 호출하지 않았다.
Byte Buddy 동적 agent, Netty macOS DNS resolver 경고와 의도적 실패 테스트의 Kafka retry 로그는 별도로 구분한다.

## 설계 판단과 한계

- 사용자 요청에 따라 #16 위에 쌓인 작업 브랜치를 사용했다. develop으로 임의 checkout/merge하지 않았다.
- 시장 이벤트 projection은 명시적 SQL upsert/row lock이 핵심이므로 기존 JdbcTemplate을 사용했다.
  JPA 기본 정책 예외와 비용은 ADR에 기록했다. SQL·마이그레이션은 직접 유지해야 한다.
- 후속 SSE 전달 근거로 내구성 Outbox를 선택했다. 실제 전송/완료 표시는 후속 구현이므로 대기 행은 쌓인다.
- known bar/alert도 별도 보관하여 처리 성공으로 가장하지 않는다. 미지원 기능이 많으면 격리 저장량이 증가한다.
- 실시간 최신성을 Kafka 수신 사실만으로 단정하지 않는다. /snapshot은 계속 DATA DB가 근거이며 consumer lag를 고려해야 한다.
- 자동 상태 삭제·Kafka reset·마이그레이션 clean을 제공하지 않는다. 보존 범위/운영 재처리·SASL/TLS는 별도 배포 설계다.
- 실제 키움 연속 수신·FE/SSE·운영 동시 부하·원격 CI 검증은 이번 작업에 포함되지 않는다.

## 최종 리뷰 보강

별도 리뷰어가 지적한 두 건을 테스트로 재현하고 수정했다.

1. 순서 충돌로 격리한 ID를 seen에 예약하지 않아, 같은 ID로 더 큰 orderKey를 보내면 적용되던 문제.
   `quarantinedOrderCollisionReservesItsIdentityAcrossRestart`가 QUARANTINED 대신 APPLIED로 실패함을 확인했다.
   충돌 fingerprint/outcome도 같은 transaction으로 저장하고 재시작 후에도 동일/변경 재전달을 격리한다.
2. 허용한 추가 JSON 소수 필드의 double 변환으로 다른 payload가 같은 fingerprint가 되던 문제.
   `additionalDecimalsKeepTheirFullPrecisionInCollisionFingerprint`가 실패함을 확인하고 BigDecimal decoding으로 수정했다.


## 최종 결과

`PIPELINE_INTEGRATION=true ./mvnw -B -ntp -Dmarket.benchmark=true spotless:apply verify`:
**53개 테스트, 실패 0, 오류 0, 건너뜀 0. Spotless 및 실행 JAR 패키징 성공.**
성능 측정 테스트 3개가 포함된다. 일반 CI는 opt-in 저장소/성능 테스트를 실행하지 않는다.
별도 최종 리뷰의 중요 결함 2건은 위 회귀 테스트 RED→GREEN 및 전체 suite로 해결했다.

### 성능 영향

신규 Consumer 목표는 단일 record 처리마다 고정된 SQL 수와 DB commit 경계를 유지하는 것이다.
APPLIED는 최대 6개 SQL(upsert/lock/seen 조회/seen 저장/latest 갱신/outbox 저장),
별도 DB pool 최대4, poll 최대1이다. latest 조회는 실제 EXPLAIN에서 PRIMARY/const 확인.
SQL 수는 코드 경로 기준이며 네트워크 BEGIN/COMMIT·드라이버 round trip은 별도다.

로컬 macOS arm64/Java21/MySQL8.4, 단일 스레드, 동일 종목의 120개 증가 순서 이벤트 중
20개 워밍업 후 100개를 측정했다. DB commit 포함, Kafka poll/offset commit은 제외한다.

| 측정 | p50 | p95 | 처리량 | 오류 |
| --- | --- | --- | --- | --- |
| 리뷰 수정 전 로컬 실행 | 114.489ms | 285.269ms | 8.36건/초 | 0 |
| 리뷰 수정 후 최종 실행 | 15.162ms | 22.720ms | 57.10건/초 | 0 |

로컬 부하 편차가 크고 수정은 정확성 보강이므로 수치 차이를 성능 개선으로 주장하지 않는다.
운영 유입량에 충분한 처리량인지 검증하지 않았다. 운영 전 Kafka 유입량·lag·동시 부하·CPU/메모리를
별도 측정해야 한다. DB 단독 처리량을 end-to-end Kafka 처리량으로 해석하지 않는다.

## 커밋 범위

계약 → 영구 상태 → Kafka 연결 → 리뷰 수정 → 실행/검증 문서 순서로 커밋한다.
#16 커밋은 변경하지 않았으며 원격 push·PR 생성·develop 병합은 수행하지 않았다.
