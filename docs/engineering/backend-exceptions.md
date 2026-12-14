# 전역 예외처리 사용 기준

이 문서는 backend 로컬 구현 지침이다. 클래스 배치는 [도메인별 계층 구조](architecture.md)를 따른다. 공통 정책은 [예외처리 기준](error-handling.md), 검증 조건은 [CONSTRAINTS](../../CONSTRAINTS.md)를 따른다.

## 처리 경계

```text
Controller → 도메인별 Advice (명시한 업무 실패)
           → GlobalExceptionHandler (MVC, DB, 알 수 없는 실패)
           → ApiErrorCode → ApiProblems → ProblemDetail
```

- GlobalExceptionHandler는 가장 낮은 우선순위의 fallback이다. 기존 MarketErrors와 QuoteStreamErrors는 우선순위 0으로 기존 응답과 스트림 정리를 담당한다.
- 새 도메인 Advice는 GlobalExceptionHandler를 확장하고 대상 Controller 및 우선순위를 명시한다. 필드별 400만 invalidRequest에서 확장한다. final인 MVC 5xx 분류와 공통 fallback은 재정의하지 않는다.
- 도메인 예외는 원인을 보존한 RuntimeException이다. 각 도메인의 domain/service/exception에는 HTTP status나 Spring web 타입을 넣지 않는다. HTTP 매핑은 API 카탈로그가 소유한다.
- 알 수 없는 오류를 IllegalArgumentException이라는 이유만으로 400으로 바꾸지 않는다. 사용자 입력이 원인인 경우만 해당 도메인의 검증 실패로 번역한다.

| 경로 | 응답 |
| --- | --- |
| MVC 4xx | 원래 HTTP 상태·Allow/Accept 등 헤더 + INVALID_REQUEST |
| MVC 5xx | 원래 HTTP 상태 + INTERNAL_ERROR |
| SQL 문법·없는 컬럼·권한·무결성·미분류 DB 실패 | 500 INTERNAL_ERROR |
| 확인된 일시 DB 실패 | 503 DEPENDENCY_UNAVAILABLE |
| 알 수 없는 Exception | 500 INTERNAL_ERROR |
| 이미 committed된 HTTP 응답 | 다시 쓰지 않음 |

공통 오류의 retryable은 false다. 503이라는 이유로 주문을 다시 보내지 않는다. 조회와 같이 안전한 사용 사례가 복구 정책을 확인한 경우에만 도메인 오류 계약에서 제한 재시도를 결정한다. DatabaseFailures는 상태의 분류만 하며 재접속·재시도를 실행하지 않는다.

DB 분류는 Spring transient/recoverable 타입과 JDBC SQLState를 확인한다. 원인·nextException 중 알려지지 않은 SQLState나 영구 상태/타입이 하나라도 있으면 500으로 남긴다. Hikari처럼 같은 원인을 두 경로로 가리키는 것은 중복 검사 없이 처리하고, 현재 탐색 중인 노드로 돌아가는 실제 순환만 차단한다. 무한 원인 순환/과도한 체인은 보수적으로 처리한다. SQLState allowlist 확대는 제공자 문서와 실제 실패 회귀 테스트를 함께 제출한다.

## 변경 시 검증

1. ApiProblemType을 구현한 ApiErrorCode 또는 도메인의 API 오류 카탈로그에 공개 code/status/detail/retry 정책을 작성한다.
   도메인 Advice에서도 ApiProblems.response로 공통 응답/헤더/로그를 재사용한다.
2. MockMvc의 실제 resolver 경로에서 status, body.status, code, retryable, application/problem+json, no-store, traceId와 프레임워크 헤더를 검증한다.
3. 의존성 실패는 일시 오류와 문법/권한/미분류 오류를 함께 테스트한다. cause를 보존하고 SQL·원문 예외 메시지·query string이 응답/공통 오류 로그에 없는지 확인한다.
4. JDK 21로 Maven verify를 실행한다. ErrorHandlingArchitectureTests가 독립 Advice와 Controller 안의 로컬 예외 처리기를 탐지한다. 위반/정상 fixture로 검사 자체도 검증한다.

instance는 요청 경로나 query가 아닌 서버 발급 urn:uuid:<traceId>다.

공통 로그는 오류 code·서버 traceId·예외 클래스만 기록한다. 임의 SQLException의 stack trace/message를 그대로 출력하지 않는다. traceId가 응답의 X-Trace-Id 및 body와 일치하는지 검사한다.

Security filter의 401/403과 proxy 오류는 이 Advice를 거치지 않을 수 있다. 보안 기능 도입 시 EntryPoint/AccessDeniedHandler의 응답 계약을 별도로 검사한다. 시작된 SSE는 기존 스트림 경계의 close 및 오류 이벤트 계약을 유지한다.

## 의존성과 성능 증거

ArchUnit 1.5.1은 테스트 전용 구조 검사 의존성이다. 공식 Maven Central 배포 및 Apache-2.0/BSD 라이선스를 확인했다. 런타임 이미지에는 포함하지 않는다.

ErrorHandlingPerformanceTests는 실제 DB·네트워크를 쓰지 않는 MockMvc 경계 비교다. baseline은 Spring ResponseEntityExceptionHandler, current는 공통 Advice다. 동일 JVM에서 3라운드, 각 100회 warmup 및 300개 표본, 짝수 라운드에 순서를 바꾼다. 결과는 target/performance/global-errors.csv에 남는다. 실행 결과를 전체 서비스 지연이나 운영 SLO 통과로 해석하지 않는다.

2026-12-15 Windows/JDK 21 측정 p95 범위(ms):

| 경로 | baseline | current |
| --- | --- | --- |
| 정상 200 | 0.2072–0.8005 | 0.2495–0.3097 |
| MVC 400 | 0.4782–0.6911 | 0.5432–0.5630 |

모든 표본의 상태 코드를 확인했다. 정상/400 경로에 외부 I/O가 추가되지 않았다. 표본 변동이 있어 속도 개선을 주장하지 않는다. DB 장애 복구 시간, 보안 필터와 실제 HTTP 부하는 별도 기능의 측정 범위다.

## 참고와 적용 범위

[Hianna의 전역 예외처리](https://hianna.tistory.com/1205)와
[Baeldung의 Spring REST 예외처리](https://www.baeldung.com/exception-handling-for-rest-with-spring)의 중앙 Advice·카탈로그 구조를 참고했다.
기존 API의 호환성과 RFC 9457·비밀 비노출 정책은 ImHear의 기준을 우선 적용했다.
[Spring의 REST 오류 응답](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-ann-rest-exceptions.html),
[Spring JDBC 예외 계층](https://docs.spring.io/spring-framework/docs/current/javadoc-api/org/springframework/dao/DataAccessException.html).

뉴스·공시 PR #27의 도메인 Advice 및 어댑터는 해당 PR에서 이 공통 경계에 연결해야 한다. URL·해시·기업코드 검증과 프런트엔드 파싱 계약은 이 전역 처리기 PR의 변경 범위가 아니다.
