# 전역 예외처리 사용 기준

이 문서는 backend 로컬 구현 지침이다. 클래스 배치는 [도메인별 계층 구조](architecture.md), 공통 정책은 [예외처리 기준](error-handling.md), 검증 조건은 [CONSTRAINTS](../../CONSTRAINTS.md)를 따른다.

## 처리 경계

```text
Controller → Service → BusinessException(업무 코드·cause)
                       ↓
GlobalExceptionHandler ← ApiProblemCatalog Bean(도메인별 HTTP 매핑)
  → ApiProblems → RFC 9457 ProblemDetail
  ├ MVC 입력 오류 → 400 + 안전한 fieldErrors
  ├ MVC 5xx·내부 결함 → 원래 상태 + INTERNAL_ERROR
  └ DB 실패 → 확인된 일시 장애만 503
```

기존 MarketErrors와 QuoteStreamErrors는 우선순위 0으로 기존 응답과 스트림 정리를 담당한다. 공통 처리기는 가장 낮은 우선순위이며 기존 계약을 일괄 교체하지 않는다.

## 새 도메인에서 사용하는 순서

1. `domain/{기능}/exception`의 업무 오류 enum이 `BusinessErrorCode`를 구현한다. `code()`는 안정된 식별자만 반환한다. HTTP 타입과 사용자 입력을 넣지 않는다.
2. Service는 `throw new BusinessException(업무코드)`를 사용한다. 기술 실패를 업무 실패로 번역할 때는 원래 cause를 두 번째 인자로 보존한다. 구체적인 실패 타입이 필요하면 BusinessException을 상속할 수 있다.
3. `controller`의 API 오류 enum/record가 `ApiProblemType`의 code/status/detail/retryable을 구현한다. code는 업무 코드와 일치시키고 detail은 검토한 한국어 안내를 사용한다.
4. 도메인 `config`에서 `ApiProblemCatalog` Bean을 등록한다. 중앙 처리기가 모든 카탈로그를 생성자 주입받아 한 번 색인한다. 도메인마다 Advice를 추가할 필요가 없다.

```java
// domain/{기능}/config: API 오류 enum의 공개 매핑을 등록
@Bean
ApiProblemCatalog documentProblems() {
    return ApiProblemCatalog.of(DocumentApiError.values());
}

// domain/{기능}/service: HTTP 상태·응답 객체 없이 업무 거절
throw new BusinessException(DocumentFailureCode.DOCUMENT_NOT_FOUND);
```

이 코드는 후속 도메인 작성 예다. 회원·주문·뉴스·공시 기능이 이번 PR에 구현되었다는 뜻은 아니다.
실제로 컴파일·실행하는 전체 예는 [BusinessFixtures](../../src/test/java/fixtures/errors/BusinessFixtures.java)와
[BusinessExceptionApiTests](../../src/test/java/com/imhear/backend/global/error/BusinessExceptionApiTests.java)에 있다. 서로 다른 두 도메인의 Service → 공통 예외 → 카탈로그 → HTTP 404/422를 검증한다.

- 코드 형식: `[A-Z][A-Z0-9_]{0,99}`. 공통 코드와 충돌하거나 도메인 간 중복이면 기동을 실패시킨다.
- 등록 상태는 4xx/5xx, detail은 1~1,000자의 공백 아닌 고정 문구여야 한다. 등록 시 값을 복사해 이후 공급 객체 변경이 응답을 바꾸지 못한다.
- 미등록 업무 코드는 500 INTERNAL_ERROR다. 내부 식별자나 예외 메시지를 대신 공개하지 않는다.
- 카탈로그는 API 계층의 계약이다. BusinessErrorCode·BusinessException에는 Spring HTTP/Web 의존성이 없으며 ArchUnit으로 확인한다.
- 카탈로그 등록만으로 업무 조건·권한·멱등성 검증이 생기지는 않는다. 실제 기능의 Service/Domain과 계약 테스트에서 구현한다.

## 입력 검증

Boot BOM의 `spring-boot-starter-validation`으로 실제 Jakarta Validation provider를 연결한다.
요청 DTO는 `@Valid @RequestBody`와 Jakarta 제약으로 검증한다. MVC 메서드 인자의 제약은 Spring의 기본 메서드 검증을 사용한다. Controller에 무조건 `@Validated`를 붙여 AOP 검증 경로로 바꾸지 않는다.

- MethodArgumentNotValidException 및 입력 HandlerMethodValidationException은 400 INVALID_REQUEST다.
- 필수값 누락·타입 불일치에도 fieldErrors를 제공한다. 잘못된 JSON은 일반 400 안내만 제공한다.
- 반환값 제약 위반은 서버 결함이므로 500 INTERNAL_ERROR이며 입력 수정 안내를 붙이지 않는다.
- fieldErrors는 최대 20개다. field는 선언된 DTO의 최상위 필드/메서드 인자이며 중첩 경로·배열 인덱스·Map key를 제거한다. 확인할 수 없는 이름/객체 전체 오류는 request다.
- code는 REQUIRED / OUT_OF_RANGE / INVALID_VALUE, message는 중앙의 고정 한국어 안내다. validator의 defaultMessage·인자·거절값은 직렬화하지 않는다. 커스텀 validator에도 사용자 입력을 공개 문구에 붙이지 않는다.
- 문구와 필드 확장이 필요하면 API 계약과 비노출 회귀 테스트를 함께 변경한다.

기본 동작으로 충분하면 추가 Advice를 만들지 않는다. 도메인 전용 오류 변환/필드 검증이 필요한 경우에만 GlobalExceptionHandler를 확장하고 Controller 범위와 우선순위를 한정한다. 하위 Advice의 생성자는 `List<ApiProblemCatalog>`를 주입받아 `super(catalogs)`로 전달한다. invalidRequest를 확장할 때는 기본 구현을 재사용한다. final인 MVC 5xx 분류와 공통 fallback을 재정의하지 않는다.

## 상태·복구·공개 정보

| 경로 | 응답 |
| --- | --- |
| 등록된 BusinessException | API 카탈로그의 HTTP 상태·코드·안내·retry 정책 |
| 미등록 업무 코드·알 수 없는 Exception | 500 INTERNAL_ERROR |
| MVC 4xx | 원래 상태·Allow/Accept 등 헤더 + INVALID_REQUEST |
| MVC 5xx | 원래 상태 + INTERNAL_ERROR |
| SQL 문법·없는 컬럼·권한·무결성·미분류 DB 실패 | 500 INTERNAL_ERROR |
| 확인된 일시 DB 실패 | 503 DEPENDENCY_UNAVAILABLE |
| 이미 committed된 HTTP 응답 | 다시 쓰지 않음 |

알 수 없는 IllegalArgumentException을 무조건 400으로 바꾸지 않는다. 공통 오류의 retryable은 false다. 503이라는 이유로 주문을 다시 보내지 않는다. 조회 등 안전한 사용 사례의 복구 정책이 확인된 경우에만 도메인 카탈로그에서 제한 재시도를 허용한다. 분류기는 실제 재접속·재시도를 실행하지 않는다.

DB 분류는 Spring transient/recoverable 타입과 JDBC SQLState를 확인한다. 원인·nextException에 미분류/영구 상태·타입이 있으면 500으로 남긴다. Hikari처럼 동일 원인을 두 경로로 참조하는 경우와 실제 순환을 구분하고, 과도한 체인은 보수적으로 처리한다. SQLState 없는 일반 SQLException은 하위 cause/nextException에서 확인된 일시 원인이 있을 때만 문맥 래퍼로 인정한다. 미분류 SQL 종단 예외가 하나라도 있으면 다른 형제/상위 예외의 일시 신호와 관계없이 500이다. SQLState allowlist 확대는 제공자 문서와 회귀 테스트를 함께 제출한다.

instance는 요청 경로/query가 아닌 서버 발급 urn:uuid:<traceId>다. 공통 로그는 code·traceId·예외 클래스만 기록하며 stack trace/message를 그대로 출력하지 않는다. 응답 헤더 X-Trace-Id와 body.traceId가 일치해야 한다. 원인 객체는 내부에 보존한다.

Security filter의 401/403과 proxy 오류는 이 Advice를 거치지 않을 수 있다. 보안 기능 도입 시 EntryPoint/AccessDeniedHandler를 별도 연결·검증한다. 시작된 SSE는 기존 close/오류 이벤트 계약을 유지한다.

## 변경 시 검증

1. 업무 코드·API 카탈로그를 함께 등록하고, 미등록/중복·공통 코드 충돌·잘못된 매핑의 실패를 확인한다.
2. 실제 Spring/MockMvc resolver에서 status/body.status/code/retryable/Content-Type/no-store/traceId·프레임워크 헤더를 검사한다.
3. 실제 Jakarta provider로 정상 입력·DTO/메서드 인자 검증·반환값 500·중첩 Map 비노출·오류 20개 상한을 확인한다.
4. DB 일시/영구/미분류 오류, committed 응답, 원인 보존·응답/로그 비노출을 회귀 검증한다.
5. JDK21 Maven verify로 Spotless·구조 검사를 실행한다. ErrorHandlingArchitectureTests는 독립 Advice/Controller 로컬 처리기와 업무 HTTP 의존성을 탐지한다. 기존 Market/SSE만 정확한 FQN으로 면제한다.

## 의존성과 성능 증거

ArchUnit 1.5.1은 테스트 전용 구조 검사다. validation starter는 Boot BOM 버전과 Jakarta/Hibernate Validation을 사용하며 별도 버전·Lombok을 추가하지 않는다.

ErrorHandlingPerformanceTests는 외부 DB/네트워크 없이 MockMvc 경계 비용을 측정한다.
정상 200/MVC 400은 Spring ResponseEntityExceptionHandler와 current를 같은 JVM에서 순서 교대로 비교하고, 업무 404/DTO 검증 400은 신규 경로로 측정한다. 각 3라운드·100회 warmup·300표본이며 실제 상태를 검사한다. 결과는 target/performance/global-errors.csv, 최종 수치는 PR 검증 표에 기록한다. 전체 API SLO나 속도 개선으로 해석하지 않는다.

## 참고와 적용 범위

[공유 대화](https://chatgpt.com/share/6b20e9c2-0b74-83e8-81eb-630627f53221)의 공통 업무 예외·도메인별 코드·중앙 처리·입력 검증 방향을 반영했다.
예시의 BaseErrorCode/CustomException은 HTTP 없는 BusinessErrorCode/BusinessException과 API 측 ApiProblemType/카탈로그로 나누었다.
기존 global/error와 RFC9457 응답을 유지하며 ErrorResponse 중복 DTO·성공 ApiResponse·Lombok·빈 global/config/common 클래스를 추가하지 않았다. 프로젝트의 Boot4/Java21은 그대로 사용한다.

[Hianna](https://hianna.tistory.com/1205), [Baeldung](https://www.baeldung.com/exception-handling-for-rest-with-spring),
[Spring REST 오류](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-ann-rest-exceptions.html),
[Boot4 validation](https://docs.spring.io/spring-boot/4.0/reference/io/validation.html),
[MVC7 validation](https://docs.spring.io/spring-framework/reference/7.0/web/webmvc/mvc-controller/ann-validation.html).

뉴스·공시 PR #27의 도메인 연결·URL/해시/기업코드와 프런트엔드 파싱 계약은 해당 기능 PR에서 다룬다.
