# Backend 구조·영속성 기준

기준일: 2026-12-15. 이 문서는 backend 패키지 배치·계층 책임의 기준이다.
새 코드의 기본 구조는 `global`과 `domain/{기능명}`이다. 이전 목표안의 최상위 도메인+`api/application/infrastructure`·`shared` 배치는 이 기준으로 대체한다.
공통 문서의 application 서비스 표기는 사용 사례 역할을 뜻하며, 이 저장소의 패키지는 service로 배치한다.
기존 코드는 기능 단위로 전환한다. 현재 전체 패키지 이동이나 JPA/MyBatis 도입이 끝났다는 뜻은 아니다. 실제 구현·의존성은 작업 브랜치와 pom.xml에서 확인한다.

## 기본 구조: 도메인별 계층을 가진 단일 애플리케이션

```text
com.imhear.backend/
  ImhearBackendApplication.java
  global/
    config/                 # 여러 도메인이 쓰는 설정: Security·Swagger·Web 등
    error/                  # 공통 예외처리·API 오류 카탈로그 계약·응답 작성·DB 실패 분류
    common/                 # 실제로 여러 도메인이 재사용하는 공통 객체
  domain/
    {기능명}/               # market·documents·user·trading·notification 등
      controller/           # HTTP 경계·OpenAPI·도메인 Advice와 API 오류 카탈로그
      service/              # 사용 사례·업무 순서·트랜잭션
      repository/           # 저장소 접근 계약·JDBC/JPA/MyBatis 구현
      domain/               # 업무 규칙·상태·값 객체·필요한 엔티티
      dto/                  # 요청·응답 또는 명시적인 조회 데이터
      exception/            # HTTP에 독립적인 도메인 실패
      config/               # 해당 도메인 전용 설정과 Bean 조립
```

필요한 클래스가 있을 때 패키지를 만든다. 실제 이벤트/스트림 기능에는 `domain/{기능명}/events`·`stream` 같은 응집된 묶음을 둘 수 있다.
조회 전용 기능에 가짜 Entity, 빈 계층, 형식적인 ServiceImpl·BaseTimeEntity를 추가하지 않는다.
`ImhearBackendApplication`은 공통 루트에 두고, 패키지를 이동할 때 컴포넌트 스캔 범위를 확인한다.

### 책임과 의존 방향

기본 요청 흐름은 **Controller → Service → Repository**, 업무 판단은 **Service → Domain**이다. 설정 코드는 각 객체를 조립한다.

| 위치 | 책임 | 의존 경계 |
| --- | --- | --- |
| `controller` | 인증 컨텍스트·입력·HTTP 변환·OpenAPI, 도메인 Advice·API 오류 매핑 | Service의 공개 기능 호출. SQL·EntityManager·증권사 client 직접 사용과 업무 판단은 해당 계층으로 위임 |
| `service` | 사용 사례·업무 순서·트랜잭션, 도메인 모델과 저장소 호출 | Controller·HTTP status·ProblemDetail에 의존하지 않음 |
| `repository` | 저장소 접근 계약, 실제 SQL·Mapper·영속/외부 I/O 어댑터와 실패 번역 | Controller·Service를 역참조하지 않음 |
| `domain` | 업무 규칙·불변 조건·상태 전이·값 객체·필요한 엔티티 | HTTP·요청 DTO·Controller·저장 구현에 의존하지 않음 |
| `dto` | 외부 요청·응답 및 명시적인 조회 결과 | 영속 엔티티와 분리. API에서 엔티티를 직접 직렬화하지 않음 |
| `exception` | 업무 실패 타입·의미·원인 보존 | HTTP 매핑은 API 카탈로그에 두고 예외 자체에는 Spring HTTP 타입을 넣지 않음 |
| 도메인 `config` | 전용 Bean·설정 검증·연결 자원 조립 | 업무 호출 계층으로 사용하지 않음 |
| `global/config` | 여러 도메인에 공통인 설정·인프라 연결 조립 | 한 도메인 전용 연결·옵션은 해당 도메인의 config에 유지 |
| `global/error` | 공통 HTTP 실패·카탈로그 계약·ProblemDetail·추적 ID·DB 실패 분류 | 개별 도메인의 업무 판단을 가져오지 않음 |
| `global/common` | 실제로 둘 이상의 도메인에 재사용되는 공통 객체 | 도메인 전용 DTO·서비스·임의 유틸의 보관 장소로 쓰지 않음 |

- 도메인 간 호출은 공개 Service 메서드나 명시한 계약을 사용한다. 다른 도메인의 엔티티·repository·mapper를 직접 참조해 업무 규칙을 우회하지 않고 순환 의존을 제거한다.
- 서비스 인터페이스는 실제 대체 구현이나 모듈 경계가 필요할 때 만든다. 모든 Service에 ServiceImpl을 만들지 않는다.
- 설정은 검증된 @ConfigurationProperties와 Spring 관리 Bean으로 주입한다. pool/client 수명과 close를 관리한다.
- API DTO·영속 엔티티·외부 제공자 DTO를 구분한다. HTTP 오류는 [공통 예외처리 사용법](backend-exceptions.md), 공개 계약은 [예외처리 기준](error-handling.md)과 [품질 계약](../../CONSTRAINTS.md)을 따른다.
- 현재 JDBC 읽기 모델과 상태/테이블 소유권은 유지한다. 패키지 정리와 저장 기술·DB 스키마 전환은 별도 변경으로 나눈다.

### 기존 코드의 이동 기준

#48에서 시세 조회와 기간 차트를 `domain/market`에 통합했다. `events`와 `stream`은 그 아래에 독립된 기능 묶음으로 유지한다.
`MarketLayerArchitectureTests`는 이전 루트 재생성, 조회 Controller·Service의 직접 저장소 I/O 의존, Repository의 상위 계층 참조, 업무 모델의 HTTP 의존 등을 검사한다.
이벤트·스트림 내부의 책임 분리와 설정의 업무 로직 포함 여부는 코드 리뷰에서 확인한다.

| 기존 파일/역할 | 목표 위치 |
| --- | --- |
| `market/MarketController`·`MarketService` | 각각 `domain/market/controller`·`service` |
| `market/PipelineStore`·`RedisMysqlPipelineStore` | `domain/market/repository` |
| `market/MarketData`의 요청·응답/조회 구조 | `domain/market/dto`. 업무 값 객체가 섞였으면 해당 부분을 domain으로 분리 |
| `market/MarketErrors`·API 오류 카탈로그 | `domain/market/controller`. 기존 응답의 호환성 전환은 별도로 검증 |
| `market/MarketFailure` | `domain/market/exception`. 기존 조회 HTTP 상태 매핑은 `controller/MarketErrors`에서 담당. API 카탈로그 전환은 별도 작업 |
| `MarketConfiguration`·`MarketSettings`·`PipelineConnections`·`MarketCachePolicy` | 도메인 전용이므로 `domain/market/config` |
| `MarketOpenApiConfiguration`의 공통 OpenAPI 설정 | `global/config` |
| 기존 `market/events`·`stream` | 우선 `domain/market` 하위에서 기능 묶음을 유지. 내부 책임 분리는 후속 단계 |
| 뉴스·공시의 Controller/Service/저장소/DTO | 해당 기능 작업에서 `domain/documents` 하위 같은 역할로 배치 |

이 표는 이동 기준이며 구현 완료 목록이 아니다. 새 기능/계층은 목표 배치를 따른다. 기존 구조의 버그 수정은 관련 범위에 한정하고, 한 도메인이 예전 루트와 새 루트에 중복 구현되지 않도록 전환 범위를 정한다.
다른 작성자의 코드나 담당 밖 도메인까지 한꺼번에 이동하지 않고 요청된 기능 범위와 담당자 합의에 따라 진행한다.

## 영속성 기술 결정

| 대상                                                         | 기본 선택             | 적용 조건                                                                |
| ------------------------------------------------------------ | --------------------- | ------------------------------------------------------------------------ |
| 회원·관심종목·계좌 연결·주문 상태 등 Spring 소유 업무 데이터 | Spring Data JPA       | 새 영속 기능의 기본값. 상태 변경·연관·트랜잭션을 명시                    |
| 복잡한 조인·집계·동적 검색·대량 읽기 모델                    | MyBatis 선택          | JPA projection/JPQL과 비교해 SQL 제어·성능 이점과 도입 이유를 PR에 기록  |
| DATA 소유 시장 테이블·기존 JdbcTemplate 읽기                 | 기존 어댑터 유지 가능 | 읽기 계약·회귀 검증을 보존하며 해당 기능 변경 시 선택적으로 MyBatis 전환 |

JPA와 MyBatis를 모두 설치해야 하는 규칙은 아니다. JPA를 새 업무 영속성의 기본으로 하고 MyBatis는 구체적 SQL 요구가 있을 때 추가한다. 도입 PR에서 Spring Boot BOM과 호환 starter/driver를 확인한다. 현재 Maven을 다른 빌드 도구로 임의 전환하지 않는다.

### JPA 필수 기준

- 트랜잭션은 service 계층의 사용 사례 경계에 둔다. 조회는 필요한 범위에서 readOnly=true를 사용하되 이를 권한·쓰기 차단 장치로 해석하지 않는다. 내부 호출·비동기 경계·rollback 조건을 검증한다.
- JPA 도입 시 spring.jpa.open-in-view=false를 기본으로 두고 트랜잭션 안에서 DTO/projection으로 변환한다. 지연 로딩을 Controller/직렬화에 맡기지 않는다.
- 연관은 명시적으로 설계하고 LAZY 조회를 기본으로 검토한다. 필요한 fetch plan을 쿼리별로 정하며 N+1은 실제 SQL 수로 확인한다. 엔티티에 @Data·무제한 setter·연관 전체 toString을 사용하지 않는다.
- 목록은 정렬·상한·페이지 계약을 가진다. total이 필요 없는 목록에는 Slice/커서 방식을 검토한다. collection fetch join과 DB pagination을 무검증 결합하지 않는다.
- 경합 쓰기는 @Version·조건부 갱신·필요한 잠금과 DB 제약으로 보호하고 실제 MySQL 동시성 테스트로 입증한다.
- JPA ddl-auto는 운영/공유 환경에서 validate 또는 none으로 두며, 버전 있는 Flyway 마이그레이션을 기본으로 한다. 기존 DATA 마이그레이션 소유권과 분리하고 두 도구가 같은 테이블을 변경하지 않게 한다.

### MyBatis 및 혼용 기준

- Mapper/SQL은 domain/{기능명}/repository에 두고 결과는 조회 전용 DTO로 받는다. 값은 #{...}로 바인딩하며 동적 정렬·식별자는 서버 allowlist로 제한한다. 사용자 입력을 ${...}에 넣지 않는다.
- JPA와 MyBatis로 같은 업무 상태를 각각 쓰는 경로를 만들지 않는다. 혼용 쓰기가 필요한 예외는 사유·소유자·정합성 검증을 남긴다.
- 같은 트랜잭션에 참여해야 하면 동일 DataSource/Connection 참여와 transaction manager 구성을 통합 테스트한다. @Transactional 하나로 결합을 가정하지 않는다.
- JPA 미반영 변경을 mapper가 읽는 경우 flush 시점을 명시한다. mapper/bulk SQL 쓰기 뒤 영속성 컨텍스트·캐시가 오래될 수 있으므로 clear/refresh 등 처리와 재조회 결과를 검증한다.
- SQL 실행계획·쿼리 수·대표 데이터 크기·p95는 [성능 기준](performance.md)으로 확인한다. framework 교체 자체를 성능 개선 근거로 쓰지 않는다.

## 단계적 적용과 검증

1. 최신 origin/develop을 기준으로 후속 이슈·브랜치를 만들고 담당 도메인·변경 파일을 정한다. 기존 미병합 작업은 보존한다.
2. 이동 전 API·오류·시세 asOf/캐시·이벤트·SSE·DB 동작의 회귀 검사와 성능 기준값을 확보한다.
3. 패키지·파일·import·테스트 위치 이동을 먼저 커밋한다. 접근 범위, 컴포넌트 스캔, Bean/Qualifier·설정 키, reflection·리소스·OpenAPI 참조를 함께 갱신한다. 공개 URL·JSON·단위·시각·검색/커서·오류 코드는 유지한다.
4. 다음 커밋에서 실제로 섞인 책임·예외 매핑을 분리한다. API 계약 변경은 소비자 PR·적용 순서·호환 기간을 명시한다. JPA/MyBatis·DB 스키마 전환은 별도 범위로 검토한다.
5. 업무 계층은 HTTP 없는 BusinessErrorCode/BusinessException을 사용하고, API 측 ApiProblemType 매핑을 도메인 config의 ApiProblemCatalog Bean으로 등록한다. 추가 도메인 Advice는 전용 변환이 필요할 때만 만들고 global/error의 중앙 처리를 재사용한다. 기존 MarketErrors의 {code,message}·SSE 정리/오류 이벤트 계약은 소비자 대응과 계약 검사 후에 전환한다. 자세한 연결 방식은 [공통 예외처리 사용법](backend-exceptions.md)을 따른다.
6. 기존 Market/SSE 처리기를 이동하면 ErrorHandlingArchitectureTests의 LEGACY 목록과 Advice 검사에 지정된 두 클래스의 정확한 FQN을 새 위치로 갱신한다. 같은 호환성 경계와 회귀 검사를 유지하고 우회용 면제·skip을 추가하지 않는다.
7. 변경 도메인의 계층 의존 검사를 추가·갱신한다. Controller의 JDBC 접근, Service/업무 모델의 HTTP 의존, Repository의 상위 계층 역참조를 실제 위반 fixture와 정상 fixture로 확인한다.
8. JDK 21에서 ./mvnw -B -ntp clean verify와 Docker 빌드, 변경 기능의 실제 DB·Kafka·SSE/소비자 계약 검사를 수행한다. 환경 의존 skip은 미검증 범위로 기록한다. 같은 조건의 성능 비교와 AGENTS·실행 문서를 갱신해 도메인별 PR을 올린다.

현재의 공유 모의계좌는 개발 제약이며 실제 사용자 계좌로 오인시키지 않는다. 증권사 주문 도입 시 로컬 DB와 외부 주문은 단일 DB 트랜잭션이 아니므로 접수·체결·결과 미확인과 재조회 계약을 먼저 정한다.

단위 테스트(업무 규칙), MVC/Security 테스트(입력·권한·오류), Testcontainers 등 실제 MySQL/Redis 통합 테스트(마이그레이션·잠금·멱등성)를 구분한다. 테스트 도구 도입 여부는 pom.xml을 확인한다.

## 도입 도구와 강제 수단

- Spring Data JPA와 필요한 MyBatis starter는 영속 기능 PR에서 도입한다. Flyway는 Spring 소유 스키마 이력, Testcontainers는 실제 DB/Redis 통합 검증의 기본 선택이다.
- ErrorHandlingArchitectureTests는 이미 도입된 공통 예외처리·업무 계층 HTTP 경계 검사다. 모든 목표 폴더와 의존 방향이 자동 강제된다는 뜻은 아니다. 각 도메인 전환 PR에서 필요한 ArchUnit 계층 검사를 연결하고 위반/정상 fixture로 검증한다. 도구를 위해 멀티모듈을 먼저 만들지 않는다.
- Spotless·Maven verify는 기존 설정을 유지한다. 의존성·테스트 컨테이너·성능 도구의 설치와 CI 연결은 해당 PR에서 검증한다.

## 공식 참고

[Boot 구조](https://docs.spring.io/spring-boot/reference/using/structuring-your-code.html),
[JPA 트랜잭션](https://docs.spring.io/spring-data/jpa/reference/jpa/transactions.html),
[MyBatis 트랜잭션](https://mybatis.org/spring/transactions.html).
[Flyway migration](https://documentation.red-gate.com/flyway/flyway-concepts/migrations),
[Testcontainers](https://java.testcontainers.org/test_framework_integration/junit_5/).
global/domain 배치·역할별 폴더명·JPA 기본·OSIV 비활성화는 ImHear의 선택이다. 공통 규칙 파일을 일괄 변경하지 않고 backend의 패키지 배치 기준을 이 문서에서 관리한다.
