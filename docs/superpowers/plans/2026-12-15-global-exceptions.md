# 전역 예외처리 구현 계획 — #28

**Goal:** MVC 및 알 수 없는 오류를 안전한 ProblemDetail로 일관되게 반환한다.
**Spec:** GitHub im-hear/imhear-backend#28 및 CONSTRAINTS.md.
**Architecture:** shared/api의 중앙 Advice·오류 카탈로그·응답 작성기, shared/infrastructure의 DB 실패 분류. 기존 MarketErrors와 SSE의 구체적인 처리 우선순위를 유지한다.
**Scope:** develop 기반 별도 브랜치/PR. 뉴스·공시의 URL/해시/기업코드 계약 수정은 #27의 별도 작업이다.
**Global constraints:** 도메인은 HTTP를 소유하지 않는다. 원인 보존, 공개 오류의 민감값 비노출, 기본 500, 기존 시세/SSE 계약 보존. 새 skip/검증 완화 금지.

## Task 1: 중앙 오류 응답과 DB 분류
Interfaces: HTTP status/code/retryable/traceId, framework headers, DataAccessException.
1. MockMvc의 실제 예외 resolver로 400/405/406/415/500 및 DB 일시/영구/미분류 테스트를 먼저 작성한다.
   Expected: 새 전역 처리기가 없어 실패한다.
2. 카탈로그·중앙 Advice·writer·DB 분류기를 구현한다. MVC의 5xx는 INTERNAL_ERROR, 구체적인 일시 DB 실패만 DEPENDENCY_UNAVAILABLE로 처리한다.
3. 기존 시세/SSE 회귀와 전체 verify를 실행한다.
   Expected: 새 테스트와 기존 필수 테스트 통과; 기존 환경 의존 skip 수는 그대로.
4. 한글 형식 커밋: [Feat] #28: 전역 예외처리와 DB 장애 분류 구현.

## Task 2: 재발 방지 검사와 개발 기준
Interfaces: Task 1의 중앙 처리기와 카탈로그.
1. ArchUnit으로 신규 독립 MVC 예외처리기의 우회를 막고 위반/정상 fixture로 검사 자체를 검증한다.
   Expected: 위반 fixture는 실패로 탐지되고 실제 코드는 통과한다.
2. AGENTS와 CONSTRAINTS에 실제 필수 검증 명령·적용 경계·코드 추가 절차를 기록한다.
3. 전체 verify 및 Docker/Linux 검사, 격리 MockMvc 응답 경로의 p50/p95를 측정한다.
   Expected: 기능·구조 검사 통과. 측정은 외부 DB/네트워크를 제외한 경계 비용으로 명시한다.
4. 한글 형식 커밋: [Test] #28: 예외처리 회귀 검사와 개발 기준 고정.

## Review Focus
- scoped advice 우선순위와 SSE 응답 커밋 이후 동작
- SQLState가 없는 래퍼, 영구 오류를 감싼 transient 예외
- MVC 기본 4xx 상태·Allow/Accept 헤더와 5xx 내부 오류 분리
- 자동 재시도 금지와 미래 주문 API의 별도 멱등성 정책
- 필터/보안 및 이미 시작한 스트림은 Advice만으로 보호되지 않는 경계

## 참고
- https://hianna.tistory.com/1205
- https://www.baeldung.com/exception-handling-for-rest-with-spring
- https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-ann-rest-exceptions.html
