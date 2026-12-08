# Backend 구조·영속성 기준

기준일: 2026-12-08. 이 문서는 팀의 기본 설계 결정이다. 현재 pom.xml에는 JPA/MyBatis가 없고 시장 읽기 어댑터는 JdbcTemplate을 사용한다. 아래 목표 구조와 도입 완료를 구분한다.

## 기본 구조: 도메인별 모듈을 가진 단일 애플리케이션

```text
com.imhear.backend/
  ImhearBackendApplication.java
  market/                 # 시세·차트 조회
    api/                  # Controller, request/response DTO
    application/          # 사용 사례, 트랜잭션
    domain/               # 업무 규칙·값 객체·엔티티(필요 시)
    infrastructure/       # JPA repository, SQL mapper, provider adapter
  user/                   # 회원·인증·설정
  trading/                # 계좌 연결·초안·승인·주문 동기화
  notification/           # 수신자·알림 이력·SSE
  shared/                 # 공통 오류·보안·설정, 업무 규칙은 각 도메인 소유
```

- 신규 기능은 도메인 안에 배치한다. 실제 구현에 필요한 하위 폴더만 만들고 단순 기능에는 빈 계층을 만들지 않는다.
- API → application → domain 방향으로 책임을 나눈다. infrastructure는 저장·외부 I/O를 구현하고 Controller가 SQL/EntityManager/증권사 client를 직접 사용하지 않는다.
- 도메인 간 호출은 공개 application 서비스나 계약 DTO를 사용한다. 다른 도메인의 엔티티·repository·mapper를 직접 참조해 업무 규칙을 우회하지 않는다. 순환 의존을 제거한다.
- 서비스 인터페이스는 실제 대체 구현이나 모듈 경계가 필요할 때 만든다. 모든 Service에 ServiceImpl을 기계적으로 만들지 않는다.
- 설정은 검증된 @ConfigurationProperties와 Spring 관리 Bean으로 주입한다. pool/client 수명과 close를 관리하고 기능 코드가 임의로 새 pool을 만들지 않는다.
- API 요청/응답 DTO, 영속 엔티티, 외부 제공자 DTO를 분리한다. 도메인 규칙은 HTTP 예외나 HTTP status를 직접 소유하지 않는다.

## 영속성 기술 결정

| 대상                                                         | 기본 선택             | 적용 조건                                                                |
| ------------------------------------------------------------ | --------------------- | ------------------------------------------------------------------------ |
| 회원·관심종목·계좌 연결·주문 상태 등 Spring 소유 업무 데이터 | Spring Data JPA       | 새 영속 기능의 기본값. 상태 변경·연관·트랜잭션을 명시                    |
| 복잡한 조인·집계·동적 검색·대량 읽기 모델                    | MyBatis 선택          | JPA projection/JPQL과 비교해 SQL 제어·성능 이점과 도입 이유를 PR에 기록  |
| DATA 소유 시장 테이블·기존 JdbcTemplate 읽기                 | 기존 어댑터 유지 가능 | 읽기 계약·회귀 검증을 보존하며 해당 기능 변경 시 선택적으로 MyBatis 전환 |

JPA와 MyBatis를 모두 설치해야 하는 규칙은 아니다. JPA를 새 업무 영속성의 기본으로 하고 MyBatis는 구체적 SQL 요구가 있을 때 추가한다. 도입 PR에서 Spring Boot BOM과 호환 starter/driver를 확인한다. 현재 Maven을 다른 빌드 도구로 임의 전환하지 않는다.

### JPA 필수 기준

- 트랜잭션은 application 서비스의 사용 사례 경계에 둔다. 조회는 필요한 범위에서 readOnly=true를 사용하되 이를 권한·쓰기 차단 장치로 해석하지 않는다. 내부 호출·비동기 경계·rollback 조건을 검증한다.
- JPA 도입 시 spring.jpa.open-in-view=false를 기본으로 두고 트랜잭션 안에서 DTO/projection으로 변환한다. 지연 로딩을 Controller/직렬화에 맡기지 않는다.
- 연관은 명시적으로 설계하고 LAZY 조회를 기본으로 검토한다. 필요한 fetch plan을 쿼리별로 정하며 N+1은 실제 SQL 수로 확인한다. 엔티티에 @Data·무제한 setter·연관 전체 toString을 사용하지 않는다.
- 목록은 정렬·상한·페이지 계약을 가진다. total이 필요 없는 목록에는 Slice/커서 방식을 검토한다. collection fetch join과 DB pagination을 무검증 결합하지 않는다.
- 경합 쓰기는 @Version·조건부 갱신·필요한 잠금과 DB 제약으로 보호하고 실제 MySQL 동시성 테스트로 입증한다.
- JPA ddl-auto는 운영/공유 환경에서 validate 또는 none으로 두며, 버전 있는 Flyway 마이그레이션을 기본으로 한다. 기존 DATA 마이그레이션 소유권과 분리하고 두 도구가 같은 테이블을 변경하지 않게 한다.

### MyBatis 및 혼용 기준

- Mapper/SQL은 infrastructure에 두고 결과는 조회 전용 DTO로 받는다. 값은 #{...}로 바인딩하며 동적 정렬·식별자는 서버 allowlist로 제한한다. 사용자 입력을 ${...}에 넣지 않는다.
- JPA와 MyBatis로 같은 업무 상태를 각각 쓰는 경로를 만들지 않는다. 혼용 쓰기가 필요한 예외는 사유·소유자·정합성 검증을 남긴다.
- 같은 트랜잭션에 참여해야 하면 동일 DataSource/Connection 참여와 transaction manager 구성을 통합 테스트한다. @Transactional 하나로 결합을 가정하지 않는다.
- JPA 미반영 변경을 mapper가 읽는 경우 flush 시점을 명시한다. mapper/bulk SQL 쓰기 뒤 영속성 컨텍스트·캐시가 오래될 수 있으므로 clear/refresh 등 처리와 재조회 결과를 검증한다.
- SQL 실행계획·쿼리 수·대표 데이터 크기·p95는 [성능 기준](performance.md)으로 확인한다. framework 교체 자체를 성능 개선 근거로 쓰지 않는다.

## 단계적 적용과 검증

기존 market 클래스 이동/영속성 전환은 별도 작은 PR에서 수행한다. 이전 API·오류 코드·가격/asOf·캐시 fallback 계약을 유지하고 repository 통합 테스트로 동등성을 확인한다. 현재의 공유 모의계좌는 개발 제약이며 실제 사용자 계좌로 오인시키지 않는다. 증권사 주문 도입 시 로컬 DB와 외부 주문은 단일 DB 트랜잭션이 아니므로 접수·체결·결과 미확인과 재조회 계약을 먼저 정한다.

단위 테스트(업무 규칙), MVC/Security 테스트(입력·권한·오류), Testcontainers 등 실제 MySQL/Redis 통합 테스트(마이그레이션·잠금·멱등성)를 구분한다. 테스트 도구 도입 여부는 pom.xml을 확인한다.

## 도입 도구와 강제 수단

- Spring Data JPA와 필요한 MyBatis starter는 영속 기능 PR에서 도입한다. Flyway는 Spring 소유 스키마 이력, Testcontainers는 실제 DB/Redis 통합 검증의 기본 선택이다.
- 의존 방향이 실제로 복잡해지면 ArchUnit 또는 Spring Modulith의 모듈 검증을 도입해 자동 검사한다. 라이브러리를 쓰기 위해 멀티모듈을 먼저 만들지 않는다.
- Spotless·Maven verify는 기존 설정을 유지한다. 의존성·테스트 컨테이너·성능 도구의 설치와 CI 연결은 해당 PR에서 검증한다.

## 공식 참고

[Boot 구조](https://docs.spring.io/spring-boot/reference/using/structuring-your-code.html),
[JPA 트랜잭션](https://docs.spring.io/spring-data/jpa/reference/jpa/transactions.html),
[MyBatis 트랜잭션](https://mybatis.org/spring/transactions.html).
[Flyway migration](https://documentation.red-gate.com/flyway/flyway-concepts/migrations),
[Testcontainers](https://java.testcontainers.org/test_framework_integration/junit_5/).
폴더명·JPA 기본·OSIV 비활성화는 위 근거를 바탕으로 한 ImHear 선택이다.
