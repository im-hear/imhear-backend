# 뉴스·공시 도메인 구조

적용 이슈: #29. Git blame으로 확인한 이종혁 작성 documents 코드만 정리했다. market는 공동 작성 이력이 있어 구조를 유지했다.

```text
documents/
  controller/  HTTP 요청·응답·OpenAPI·문서 오류 매핑
  service/     검색·페이지 구성과 조회 사용 사례
  repository/  읽기 계약 DocumentRepository + PostgreSQL JDBC 구현
  dto/         목록·회사·뉴스·공시 조회 데이터
  query/       입력 정규화·범위 검증·커서
  exception/   HTTP에 독립적인 문서 조회 실패
  config/      Spring Bean 조립·검증 설정·읽기 전용 연결 풀 생성
shared/
  api/         도메인 공통 예외처리·공개 카탈로그·ProblemDetail 작성
  infrastructure/  일시 DB 실패 분류
```

요청은 Controller → Service → Repository로 진행된다. Repository는 DATA 소유 테이블을 읽기만 하며 SQL·RowMapper·DB 실패 번역을 담당한다. Controller와 Service가 JDBC에 접근하지 않도록 구조 검사로 확인한다. DTO·query·exception은 Controller/Repository 또는 Spring HTTP 타입에 의존하지 않는다.

기존 api/application/infrastructure 표기에서 위 역할별 이름으로 이동했다. HTTP 경로, 응답 JSON, 검색·커서, SQL 정렬/페이지·권한 계약은 그대로다. DocumentStore는 DocumentRepository, PostgresDocumentStore는 PostgresDocumentRepository로 이름을 맞췄다. 다른 도메인이나 모든 저장소의 폴더명을 일괄 변경하는 규칙은 아니다.

첨부한 블로그의 Controller·Service·Repository 책임 분리를 적용했다. 읽기 API에 필요하지 않은 Entity/DAO, 중복 ServiceImpl, Lombok @Data는 추가하지 않았다. 현재 JDBC 읽기 모델과 실제 DB 소유권을 유지한다.

DocumentErrors는 GlobalExceptionHandler를 확장하고 도메인의 필드별 400과 알려진 실패만 처리한다. 5xx/미분류 DB/알 수 없는 예외는 공통 경계에서 처리한다. 별도 DocumentRoutingErrors는 중앙 MVC 처리와 중복되어 제거했다. 도메인 오류 카탈로그는 controller에, 업무 실패 타입은 exception에 둔다.

검사: DocumentLayerArchitectureTests(레이어·의존 방향), ErrorHandlingArchitectureTests(중앙 오류 경계), 기존 MockMvc·실제 PostgreSQL 조회·성능 테스트.
