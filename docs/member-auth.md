# 이메일 회원 공통 기반 (#31)

기준 develop d3407cb. 후속: [카카오 #32](https://github.com/im-hear/imhear-backend/issues/32), [구글 #33](https://github.com/im-hear/imhear-backend/issues/33).

## 범위와 구조

Spring Security·Argon2id·Redis 서버 세션을 사용한다. domain/member 안에 controller → service → repository, domain·dto·exception·config를 배치했다. 공통 보안 필터는 global/config에서 다른 도메인도 보호한다.

회원·이메일 자격증명·인증 코드는 Spring Data JPA + Spring 소유 MySQL 전용 스키마에 저장한다. Flyway db/member와 member_schema_history는 DATA 소유 MySQL·PostgreSQL과 분리된다. OSIV=false, ddl-auto=validate이며 기존 테이블을 변경하지 않는다.

이 단계는 백엔드 API다. 프런트 폼 연결, 비밀번호 복구, 패스키, OAuth2, MFA·계좌 권한은 후속이다. 로그인만으로 공유 키움계좌 접근·주문 권한을 부여하지 않는다.

## API 계약

먼저 GET /api/v1/auth/csrf로 세션 쿠키·토큰을 받고 JSON 쓰기에 X-CSRF-TOKEN을 보낸다. fetch는 credentials: include를 사용하고 인증 정보를 localStorage에 저장하지 않는다.

| 메서드·경로 | 요청 | 정상 응답 |
| --- | --- | --- |
| GET /api/v1/auth/csrf | 없음 | 200: headerName, token |
| POST /api/v1/auth/register | email, password, displayName, termsAccepted=true, privacyAccepted=true, investmentProfileConsent | 202 빈 본문 |
| POST /api/v1/auth/email-verifications | email | 202 빈 본문 |
| POST /api/v1/auth/email-verifications/confirm | token, password(가입 화면에서 정한 비밀번호 확정) | 204 |
| POST /api/v1/auth/login | email, password | 200 회원 프로필·교체된 세션 쿠키 |
| GET /api/v1/members/me | 인증 세션 | 200 회원 프로필 |
| POST /api/v1/auth/logout | 인증 세션·새 CSRF | 204 세션 폐기 |

프로필은 id·email·displayName·investmentProfileConsent다. 클라이언트 userId 대신 세션 회원을 조회한다. 투자성향 미동의는 false만 저장하며 설문·자산 정보를 수집하지 않는다. 투자금·설문 답변·계좌는 회원 테이블에 넣지 않는다. 비밀번호는 별도 email_credentials에 두므로 비밀번호 없는 소셜 회원을 동일한 회원 식별자로 확장할 수 있다. 소셜의 provider+subject 연결과 이메일 확인·계정 연결은 #32/#33에서 별도 검증한다.

이메일은 ASCII 주소·소문자 기준으로 정규화한다. 비밀번호는 15~128자이며 공백·붙여넣기를 허용하고 trim하지 않는다. 이름은 2~30자다. 필수 동의를 검사하고 동의 시각을 저장한다. 공개 서비스 전 실제 약관 버전·변경 동의 흐름은 별도 확정해야 한다.

## 인증과 동시성

PENDING → ACTIVE는 이메일 인증 성공 시에만 가능하다. 인증 전 로그인·없는 이메일·틀린 비밀번호는 동일한 401이다.

인증 코드는 SecureRandom 32바이트의 URL-safe 43자다. 메일에서 복사해 단일 입력란에 붙여넣는다. URL 쿼리에 코드를 넣지 않는다. DB에는 SHA-256 해시·회원·발급 세대·세션 결합 해시·15분 만료·사용 시각만 저장하며 용도는 전용 테이블로 분리된다.

재발급은 회원 잠금 아래 발급 세대를 올려 이전 코드를 무효화한다. 확인은 회원 → 코드 순서로 잠그며 잠금 전에는 ID만 조회해 오래된 엔티티 상태를 재사용하지 않는다. 코드 소비·비밀번호 확정·활성화는 같은 MySQL 트랜잭션이다. 다른 브라우저에서는 인증 메일을 재발급해야 한다. 확인 요청에서 비밀번호를 확정해 타인이 미리 등록한 비밀번호가 활성화되는 계정 선점 문제를 막는다. 프런트는 가입 중 비밀번호를 메모리에만 유지하고 확인 요청 후 폐기한다.

중복 이메일 가입은 같은 202이고 기존 비밀번호·동의를 덮어쓰지 않는다. 동시 unique 충돌 중 uk_member_email만 동일하게 처리하며 다른 무결성 오류는 내부 오류다. 없는/이미 인증한 이메일의 재발급도 같은 202다.

가입·확인의 해시 계산과 SMTP는 DB 트랜잭션 밖이다. 로그인도 자격증명 조회 트랜잭션이 끝난 후 해시를 검증해 JDBC 연결을 점유하지 않는다. SMTP 실패 시 PENDING 회원은 유지하고 503을 반환하므로 재발급으로 복구한다. 메일 Outbox·자동 재전송은 이번 단계에서 보장하지 않는다.

## 보안 정책

- Argon2id: salt 16바이트, 결과 32바이트, 메모리 19,456 KiB, 반복 2, 병렬도 1. Bouncy Castle 구현을 사용하며 없는 이메일도 더미 해시를 검증한다.
- 로그인 시 세션 ID를 교체하고 SecurityContextRepository에 명시적으로 저장한다. 세션에는 MemberIdentity(id)·ROLE_MEMBER만 넣고 이메일·비밀번호 해시·Entity를 넣지 않는다.
- Redis 세션: 30분 미사용 시 만료. 로그아웃은 서버 세션을 폐기한다. Redis 소실 시 재로그인이 필요하다.
- IMHEAR_SESSION 쿠키: Path=/, HttpOnly, SameSite=Lax, 기본 Secure. 명시적 localhost 개발 설정만 Secure=false다.
- 로그인 후 이전 CSRF는 폐기된다. 다시 CSRF를 받아야 로그아웃 등 쓰기가 가능하다.
- 공개 GET은 시세·뉴스·공시·기업 검색·health·활성화한 Swagger·CSRF다. 나머지는 인증을 요구한다. 운영에서는 API_DOCS_ENABLED=false를 유지한다.
- CORS는 APP_ALLOWED_ORIGINS의 명시적 origin만 허용한다. X-Forwarded-For를 직접 신뢰하지 않는다. 프록시를 도입할 때 ingress 신뢰 정책·외부 origin·HTTPS를 별도로 검증한다.
- 인증 JSON은 Content-Length와 무관하게 16 KiB 상한이다. 비밀번호·토큰·사용자 원문을 로그·오류에 넣지 않는다.
- 필터의 401/403도 공통 ApiProblems writer로 ProblemDetail·no-store·traceId를 제공한다. Redis 오류를 빈 성공으로 바꾸지 않는다.

## 공유 시도 제한

Redis 원자적 고정 구간 카운터를 사용한다. 이메일/IP 원문 대신 해시 키를 쓰며 모든 인스턴스에서 같은 namespace를 사용한다.

| 작업 | IP | 이메일 |
| --- | --- | --- |
| 로그인 | 15분 50회 | 15분 10회 |
| 가입 | 1시간 20회 | 1시간 3회 |
| 재발급 | 1시간 20회 | 1시간 3회 |
| 코드 확인 | 15분 20회 | 없음 |
| CSRF 발급 | 15분 120회 | 없음 |

429는 기다린 뒤 사용자 재시도이며 자동 재전송하지 않는다. 제한 저장소 장애 시 503으로 중단한다. 프록시 뒤에서는 신뢰할 클라이언트 IP 전달 정책을 먼저 구성한다.

## 오류

MemberError는 HTTP 독립 enum, MemberApiError는 HTTP·한국어 안내·재시도 정책 enum이다. ApiProblemCatalog에 등록하며 도메인별 Advice를 반복 생성하지 않는다.

| 코드 | HTTP | 사용자 행동 |
| --- | --- | --- |
| MEMBER_INPUT_INVALID / INVALID_REQUEST | 400 | 입력 확인 |
| EMAIL_VERIFICATION_INVALID | 400 | 코드 재발급 |
| AUTHENTICATION_FAILED | 401 | 이메일·비밀번호 확인 |
| AUTHENTICATION_REQUIRED / MEMBER_NOT_ACTIVE | 401 | 로그인 |
| CSRF_REJECTED | 403 | CSRF 새로 발급 |
| ACCESS_DENIED | 403 | 권한 확인 |
| AUTH_RATE_LIMITED | 429 | 대기 후 재시도 |
| AUTH_REQUEST_TOO_LARGE | 413 | 요청 축소 |
| AUTH_SERVICE_UNAVAILABLE | 503 | 상태 확인 후 사용자 재시도 |
| INTERNAL_ERROR | 500 | 원문 없는 traceId로 조사 |

모든 인증 오류 retryable=false다. DB 문법·스키마·미분류 오류는 기존 공통 500/503 분류를 유지한다.

## 로컬 실행

JDK 21과 Docker Desktop을 준비한다.

    ./tools/member-local.ps1 Start
    ./tools/member-local.ps1 Test
    ./tools/member-local.ps1 Run

Start는 추적하지 않는 .env.auth.local에 랜덤 로컬 비밀번호를 만들고 전용 MySQL(13316)·Redis(16389)·Mailpit(SMTP 11035, 메일함 18035)을 시작한다. 기존 DATA 데이터를 삭제하지 않는다. 이미지·볼륨 디스크 위치는 Docker Desktop의 기존 설정을 따른다.

메일함: http://127.0.0.1:18035 · Swagger: http://127.0.0.1:8080/swagger-ui/index.html

Swagger에서는 CSRF API를 Execute한 뒤 token 값을 복사하고 Authorize의 csrf 항목에 넣는다. 로그인 후에는 CSRF를 다시 발급해 Authorize 값을 갱신한다. 프런트는 동일 origin /api 프록시를 권장한다. Mailpit은 외부 메일을 발송하지 않는다. 외부 사용자 인증 전 운영 SMTP/TLS·발신 도메인·인증 정보를 안전한 환경 변수로 연결해야 한다.

기본 member.enabled=false는 회원 DB 없이 공개 조회를 실행하기 위한 설정이다. 개인 API의 인증 요구는 계속 유지된다.

## 검증·성능 계획

기준선 d3407cb: verify 246개, 실패 0, 환경 의존 skip 29. 새 통합 검사는 전용 imhear_member_test, Redis DB 15 실행별 namespace, 실제 Mailpit 메일 조회를 사용한다. 공유 DB truncate/drop·Redis flush를 하지 않는다. 일반 verify에서는 인프라 통합만 미실행, CI에서는 전용 서비스를 띄워 실행한다.

정상 가입→메일→인증→로그인→me→로그아웃, 미인증 거절, 세션 교체·재사용 차단, CSRF 교체, 만료·재발급·경쟁 인증 1회 성공, 중복 가입 자격증명 보존, 필수 동의와 시도 제한을 확인한다.

신규 성능은 localhost에서 로그인·me의 p50/p95를 기록한다. 초기 확인 목표는 로그인 p95 1.5초, 회원 조회 p95 250ms다. 전체 서비스 SLA가 아니며 배포 환경에서 동시성·Argon2 CPU/메모리 용량을 재측정해야 한다.

## 검증 기록

2026-12-17 Windows JDK 21·실제 MySQL 8.4/Redis 7.2/Mailpit: 회원 집중 검사 21개 통과. 단일 동시성, 준비 2회 후 15표본에서 로그인 p50 80ms/p95 105ms, 내 정보 p50 19ms/p95 20ms. 신규 목표 이내이며 변경 전 기능은 없었으므로 기존 대비 성능 향상으로 표현하지 않는다.

### 마이그레이션

V1 회원·인증 코드 기반 → V2 발급 세션 결합(이전 코드는 무효화 후 재발급) → V3 비밀번호 자격 분리(기존 해시 복사 후 회원 테이블의 비밀번호 컬럼 제거). 이미 적용된 마이그레이션 파일을 수정하지 않는다. 앱을 정지한 상태에서 마이그레이션 후 새 버전을 기동하며 V3 적용 후 이전 바이너리를 다시 기동하지 않는다. 롤백은 DB 백업 복원 또는 명시적 후속 마이그레이션으로 수행한다.

### 최종 검증 (2026-12-17)

| 검사 | 환경·명령 | 결과 |
| --- | --- | --- |
| 전체 회귀 | Windows JDK 21, 실제 MySQL·Redis·Mailpit 및 격리 PostgreSQL, Maven clean verify | 총 273개 중 256개 실행 통과, 기존 시세/Kafka 등 환경 의존 17개 제외 |
| 회원 통합 | 실제 HTTP·MySQL·Redis·SMTP, MemberIntegrationTests | 13개 실행 통과 |
| Linux | Dockerfile 내부 Maven verify 및 최종 이미지 빌드 | 통과. 외부 인프라를 주입하지 않는 이미지 빌드에서는 통합 42개 제외 |
| 로그인 지연 | localhost, 동시성 1, 준비 2회·측정 15회 | p50 70ms, p95 85ms |
| 회원 조회 지연 | 같은 조건 15회 | p50 20ms, p95 25ms |
| 실행 설정 | PowerShell 파서·YAML 파서, 실제 member-local.ps1 Start | 통과 |

기능 기준 커밋 929eecd와 자격 분리 커밋 9f67320을 구분했다. 로컬 Test 명령은 회원 인프라를 사용한다. 뉴스·공시 PostgreSQL 통합은 기존 문서의 DOCUMENTS_TEST_* 연결 설정을 추가하거나 CI의 격리 환경에서 실행한다. 원격 CI 성공은 이 로컬 결과와 별도이며 PR 실행 결과로 확인한다.

### 구현 중 확인한 경계

- 공유 기본키의 EmailCredential에 ID를 미리 넣으면 Spring Data가 merge 경로를 선택해 Hibernate의 null identifier 오류가 발생했다. 새 자격은 ID를 비우고 persist한 뒤 MapsId로 회원 ID를 파생하도록 수정했고 실제 가입 테스트로 확인했다.
- MySQL의 unique 오류는 uk_member_email 또는 members.uk_member_email로 전달됐다. 이 두 제약명만 중복 가입으로 처리하고 알 수 없는 무결성 오류는 내부 오류로 남긴다.
- Redis 카운터를 재사용하면 이전 테스트의 제한이 다음 실행에 남는다. 실행별 namespace와 테스트 DB 15를 사용하며 flush로 공유 상태를 지우지 않는다.
- 기존 MVC 예외 테스트는 새 필터에서 먼저 거절됐다. 유효한 테스트 사용자와 CSRF를 넣어 원래 400/405/500 검증을 유지했다. 보안 필터를 비활성화하거나 기대 상태를 낮추지 않았다.
- 사전 가입한 비밀번호가 이메일 소유자의 확인만으로 활성화되지 않게 확인 단계에서 비밀번호를 확정한다. 코드의 세션 결합·만료·재발급·경쟁 소비도 함께 검사했다.
- Redis 연결/timeout만 503으로 번역하고 스크립트·미분류 DataAccessException은 500으로 남긴다. 메일도 전달·인증 장애와 메시지 구성 결함을 구분한다.
