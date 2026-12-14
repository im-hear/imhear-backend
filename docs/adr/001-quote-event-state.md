# BE #17: 현재가 Consumer 상태 저장

BE의 Kafka 수신 상태는 DATA 원천 테이블과 별도 schema·Flyway history로 관리한다.
DATA 스키마를 BE가 수정하지 않는다. 시장 이벤트 projection/inbox/outbox에는 기존 JdbcTemplate과
TransactionTemplate을 사용한다. 회원·주문 등 신규 업무 영속성의 JPA 기본 정책과 구분한 예외다.

JPA를 도입해도 최초 종목 행 경합의 upsert와 원자적 inbox/outbox SQL 제어가 필요하다.
이번의 단순한 읽기 모델에 ORM/entity manager와 전역 datasource 자동 구성을 추가하는 비용보다
기존 SQL 어댑터에서 잠금·쿼리 수·실패 경계를 직접 검증하는 편을 선택했다.
JPA 관계 모델이 필요해지면 별도 변경에서 재평가한다.

입력 적용과 delivery_outbox를 같은 트랜잭션으로 보존한다. 로컬 메모리 publish는 프로세스 종료 시
유실될 수 있어 후속 SSE 전달 계약의 유일한 근거로 사용하지 않는다. Outbox 전송은 #18 후속 범위다.
Kafka offset은 DB commit 이후 확정한다. DB commit 뒤 offset commit 전 종료는 재전달/중복 처리로 복구한다.

Spring Kafka 4.0.9, Kafka client 4.1.2, Flyway 11.14.1은 Boot 4.0.10 BOM 관리 버전을 사용한다.
Spring Kafka/Flyway Community는 Apache-2.0 라이선스다. 기존 MySQL 8.4와 로컬 Kafka 3.9.1에서 통합 검증한다.
참고: https://docs.spring.io/spring-kafka/reference/4.0/kafka/annotation-error-handling.html
https://docs.spring.io/spring-boot/4.0/appendix/dependency-versions/coordinates.html
