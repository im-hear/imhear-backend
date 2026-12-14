# BE #17 Kafka 현재가 소비 구현 계획

사용자 승인 범위: GitHub BE #17 본문, DATA docs/quote-events.md. #16 기준 1d489d1에서 분기하며 base/#17-from-16을 보존한다.

## 설계

- 새 market.events 모듈에서 JSON 경계 검증, application 처리, JDBC 영속 어댑터, Kafka 설정을 분리한다.
- DATA 예시와 같은 envelope ID, 필수 필드, dataset/key/symbol, 시각/orderKey 및 sample을 검증한다. JSON 객체 키 순서를 정규화한 전체 payload SHA-256으로 충돌을 판별한다.
- BE 소유 MySQL 별도 schema에 Flyway migration: latest, seen, quarantine, delivery_outbox. DATA 테이블은 수정하지 않는다.
- 종목별 latest 행을 upsert 후 FOR UPDATE 잠금. seen 확인 → 순서 비교 → latest/seen/outbox를 같은 DB 트랜잭션에 기록한다. 중복은 미발행, 역순은 seen만 기록, 충돌은 격리한다.
- 정상 상태 또는 격리가 DB에 커밋된 뒤 Kafka RECORD offset을 commit한다. DB 오류는 offset을 넘기지 않고 backoff 재시도한다.
- 알려진 bar.updated/price.alert는 DEFERRED 상태로 별도 보관한다. 이 consumer는 봉·알림 기능을 수행하지 않는다. unknown/malformed는 이유와 위치를 격리한다.
- 기본 consumer disabled, 명시한 키움 dataset/topic/group만 구독, replay는 명시 opt-in. 새 group earliest, 기존 group은 committed offset 유지.
- SSE는 구현하지 않는다. 후속 기능을 위한 latest 조회와 durable delivery_outbox를 제공한다. 메모리 알림만으로 전달 완료를 주장하지 않는다.
- JDBC 선택: 기존 시장 처리 기술로 명시적 upsert/행 잠금/원자적 inbox+outbox 구현. JPA 기본 정책의 예외 근거는 ADR에 기록한다. 기존 market 파일 이동은 하지 않는다.

### Task 1: 이벤트 계약
- [x] DATA fixture 및 validator 테스트 RED → GREEN. 잘못된 key, type/version, 숫자 정밀도, 중복 JSON 키, timestamp/order mismatch 검증.
- [x] 전체 일반 테스트 통과 후 [Feat] #17 계약 커밋.

### Task 2: 내구성 상태
- [x] 실제 MySQL 테스트: duplicate, stale, ID collision, same-order collision, concurrent first updates, transaction rollback, 재시작.
- [x] Flyway 및 JDBC 어댑터, 최신 상태/발행 대기 읽기 인터페이스 구현. 격리에는 원문 대신 제한된 bytes/해시와 위치를 저장하며 로그에 원문은 출력하지 않는다.
- [x] DB 테스트/기존 suite 통과 후 [Feat] #17 영구 상태 커밋.

### Task 3: Kafka 연결
- [x] 기본 off와 설정 검증, DB commit 실패 시 offset 유지, commit 이후 재전달 멱등성을 실제 Kafka/MySQL로 확인.
- [x] Spring Kafka 컨테이너 RECORD ack + auto commit false + sync commit, DB 실패 무제한 backoff(운영 복구까지 파티션 정지), 예외 자동 skip 방지.
- [x] meter 결과별 카운터·지연, shutdown, 소비 그룹/토픽 분리 확인. 통합 통과 후 [Feat/Test] 커밋.

### Task 4: 문서·최종 검증
- [x] 격리 조회/재처리 및 보존 정책, DB 계정/마이그레이션, 로컬 실행, SSE 연결 계약 문서화.
- [x] 성능: 새 기능은 단일 consumer/고정 pool4, record1회당 bounded SQL/유일키 확인. 로컬100건 p50/p95/error/throughput 측정, 운영 SLA와 구분.
- [x] 전체 Maven verify와 실제 MySQL/Redis/Kafka 통합, fresh reviewer의 최종 검토, 필요한 수정 후 커밋.

최종 검증: docs/issue-17-verification.md. 사용자 승인된 #17 범위 완료, 이후 SSE는 별도 이슈.
