# Backend 오류 처리 품질 계약

적용: #28의 공통 HTTP 경계. 기존 MarketErrors의 공개 code/message와 SSE 수명 관리는 유지한다. 뉴스·공시의 도메인 오류 및 필드 계약은 해당 기능 PR에서 공통 처리기에 연결한다.

- 프레임워크 4xx는 원래 status와 Allow 등 의미 있는 헤더를 유지한다.
- 프레임워크 5xx는 본래 HTTP 상태와 의미를 유지하고 INTERNAL_ERROR / retryable=false로 처리한다. 구현·SQL 문법·스키마·권한·미분류 DB 오류는 INTERNAL_ERROR / 500 / retryable=false다.
- 명시적인 일시 DB 장애만 DEPENDENCY_UNAVAILABLE / 503으로 분류한다. 이 공통 경계는 자동 재시도를 승인하지 않으며 retryable=false다. 조회 API는 자체 멱등성/복구 정책을 확인한 뒤 도메인 오류로 번역할 수 있다.
- ProblemDetail의 HTTP/body.status 일치, 안전한 한국어 detail, code/traceId/retryable, no-store, application/problem+json을 검증한다.
- exception message, SQL, 요청 값, query string, 토큰은 공개 응답과 공통 오류 로그에 넣지 않는다. 원인 객체는 내부에 보존한다.
- 이미 committed된 응답은 다시 쓰지 않는다. 스트림 종료/정리는 기존 스트림 경계가 담당한다.
- 신규 업무 거절은 HTTP 없는 BusinessErrorCode/BusinessException을 사용하고, 도메인별 ApiProblemCatalog Bean을 중앙에 등록한다. 미등록 코드는 500, 중복/공통 코드 충돌·잘못된 상태/문구는 기동 시 실패한다. 등록 후 매핑 변이가 응답에 반영되지 않아야 한다.
- 입력 MethodArgumentNotValidException/HandlerMethodValidationException은 400과 안전한 fieldErrors(최대20개)를 제공한다. 반환값 검증 실패는 500이며 입력 수정 안내를 붙이지 않는다. Map key·거절값·검증기 원문 메시지는 반사하지 않는다.
- 모든 새 MVC Advice는 중앙 GlobalExceptionHandler를 확장해 분류를 재사용한다. 기존 MarketErrors/QuoteStreamErrors만 호환성 예외다.
- 오류 변경은 실제 MockMvc resolver 회귀 테스트와 분류 테스트를 추가한다. skip, 상태/코드 검증 제거로 통과시키지 않는다.
- 새 오류는 ApiErrorCode 또는 도메인 API 카탈로그에 status/code/detail/retry 정책을 함께 정의한다. 도메인 내부의 domain/service/exception에 Spring HTTP 타입을 추가하지 않는다.

필수 명령: JDK 21에서 ./mvnw -B -ntp verify. 여기에는 Spotless, HTTP 오류 계약·DB 분류·구조 검사가 포함된다.
Security filter의 401/403과 서비스 밖 proxy 오류는 Advice의 범위 밖이다. 실제 기능 도입 시 별도 계약 검사를 추가한다.

구현 절차와 호환성 경계: [Backend 전역 예외처리](docs/engineering/backend-exceptions.md).

공통 오류의 instance는 요청 경로 대신 서버가 생성한 urn:uuid:<traceId>다. 경로 변수·matrix parameter도 공개 오류에 반사하지 않는다.

패키지 배치와 역할 분리는 [Backend 도메인별 계층·영속성 기준](docs/engineering/architecture.md)을 따른다.

뉴스·공시 응답 필드 변경은 [제공·소비 경계 계약](docs/engineering/documents-boundary-contract.md)과 동일 fixture의 양쪽 검사를 적용한다.
