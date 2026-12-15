# 공유 대화 기반 전역 예외처리 보완 — #28

입력: 사용자가 제공한 ChatGPT 공유 대화(스프링부트 공통 예외처리)와 기존 PR #30.
목표: Service에서 HTTP에 독립적인 공통 업무 예외를 던지고, 도메인별 API 카탈로그를 중앙 처리기에 등록해 일관된 오류를 반환한다.

## 유지할 계약

- 실제 프로젝트의 Spring Boot 4.0.10/Java21과 global/error 배치를 유지한다.
- RFC9457 ProblemDetail, 한국어 detail/안정된 영문 code, traceId/불투명 instance/no-store를 유지한다.
- domain/service/exception은 Spring HTTP 상태에 의존하지 않는다.
- 기존 MarketErrors의 code/message 및 SSE close/오류 이벤트 계약을 유지한다.
- 회원/주문 API와 Security filter, 성공 ApiResponse·DB/도메인 전체 이동은 구현하지 않는다.

## 단계

1. 공통 업무 예외 경로
   - BusinessErrorCode(HTTP 없는 code 계약), BusinessException(cause 보존), ApiProblemCatalog(도메인 API 매핑 등록)를 추가한다.
   - GlobalExceptionHandler는 등록된 업무 코드만 매핑하고 미등록 코드는 INTERNAL_ERROR500으로 처리한다.
   - 중복·잘못된 코드/상태는 기동 시 실패한다. 카탈로그는 등록 당시 값을 보존한다.
   - 실제 Spring/MockMvc에서 두 도메인·서비스→중앙 처리, 미등록 코드·등록 충돌·기존 Advice 호환을 RED→GREEN으로 확인한다.
   - 커밋: [Feat] #28: 공통 업무 예외와 도메인 오류 카탈로그 연결.

2. 입력 검증
   - Boot BOM의 spring-boot-starter-validation을 사용한다.
   - 실제 @Valid DTO와 MVC 메서드 제약의 400 응답에 안전한 fieldErrors를 제공한다.
   - 거절 값·validator 원문 메시지는 반환하지 않고, 필드명은 선언된 DTO/파라미터로 제한한다.
   - 잘못된 JSON·타입·필수 입력·메서드/미디어 타입과 반환값 검증 5xx 의미를 유지한다.
   - 커밋: [Feat] #28: 입력 검증 오류의 안전한 필드 안내 표준화.

3. 문서·검증
   - 공유 대화의 예제와 실제 프로젝트 적용 차이, 컴파일 검증된 사용 예, 예외 흐름과 등록 절차를 개발 지침/AGENTS/PR에 반영한다.
   - Windows/Linux 전체 verify와 경계 성능을 측정하고 기존 PR에 푸시한다.
   - 구현을 복사한 검증, 기존 테스트 삭제/skip, 도메인 로직의 HTTP 결합으로 통과시키지 않는다.

## 근거

- https://chatgpt.com/share/6b20e9c2-0b74-83e8-81eb-630627f53221
- https://docs.spring.io/spring-boot/4.0/reference/io/validation.html
- https://docs.spring.io/spring-framework/reference/7.0/web/webmvc/mvc-controller/ann-validation.html
