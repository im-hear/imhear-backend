# 회원 JWT·Refresh 토큰 관리 및 이전 비밀번호 API (#31)

현재 기본 가입·로그인·복구는 [이메일·비밀번호와 선택 간편인증 계약](passkey-auth.md)이다. 이 문서의 JWT·Refresh 계약은 공통으로 사용한다. 아래 비밀번호/인증 코드 API는 호환 모드 전용이며 기본 비활성이다. 카카오 #32·구글 #33은 별도 작업이다.

## 구현과 경계

- Spring Security Resource Server·Nimbus JOSE/JWT가 RSA 서명을 검증한다. Servlet 로그인 세션과 Spring Session 의존성은 제거했다.
- Access Token은 서명 JWT, Refresh Token은 예측 불가능한 난수 토큰이다. 두 토큰은 서로 대체할 수 없다.
- JWT를 검증한 뒤 Redis의 로그인 연결도 확인한다. 완전한 무상태 방식은 아니며 로그아웃·재사용 탐지의 즉시 폐기를 위해 요청당 Redis 확인을 의도적으로 수행한다.
- MySQL은 회원·이메일 자격증명·이메일 인증, Redis는 토큰 회전·폐기·시도 제한을 담당한다. 기존 DATA MySQL·PostgreSQL과 계정/마이그레이션을 공유하지 않는다.
- Controller → Service → Repository 계층, 기존 BusinessException·ApiProblemCatalog·ProblemDetail 계약을 재사용한다.
- 패스키 프런트·갱신·이메일 확인·복구는 #34/#42에서 구현한다. 소셜로그인·증권계좌 권한은 별도다. 회원 로그인으로 키움 계좌·주문 권한이 생기지 않는다.

## TTL와 설정

| 대상 | 기본값 | 동작 |
| --- | --- | --- |
| Access Token | 5분 | 만료 후 사용할 수 없으며 재발급해도 이미 발급한 토큰의 만료 시각은 바뀌지 않음 |
| Refresh Token 미사용 | 30분 | 성공적인 회전에만 새 30분이 부여되며 최대 로그인 시각을 넘지 않음 |
| 로그인 절대 수명 | 8시간 | 계속 갱신해도 연장되지 않으며 새 비밀번호 또는 패스키 로그인 필요 |
| 활성 로그인 연결 | 회원당 10개 | 기존 브라우저 재로그인은 그 브라우저의 이전 연결을 폐기 |
| 이메일 인증 코드 | 15분 | 발급 브라우저·회원·발급 세대에 결합하고 한 번만 소비 |

설정은 MEMBER_ACCESS_TOKEN_TTL=PT5M, MEMBER_REFRESH_TOKEN_IDLE_TTL=PT30M, MEMBER_LOGIN_ABSOLUTE_TTL=PT8H, MEMBER_MAX_LOGIN_SESSIONS=10이다. 초 단위로 설정하며 access는 1초~15분, refreshIdle ≥ access, absolute ≥ refreshIdle 및 30일 이하, 연결 수는 1~50 범위다. 잘못된 설정은 기동을 실패시킨다.

Redis는 로그인 연결마다 절대 만료 시각의 EXPIREAT를 설정한다. 회전이 물리 TTL을 연장하지 않는다. 사용한 Refresh 해시는 재사용 탐지를 위해 절대 만료까지 남기며 논리적 미사용 만료도 매 요청마다 검사한다. 회원별 인덱스는 로그인 연결 조회/전체 폐기용이며 인덱스가 소실된 연결도 인증하지 않는다.

전용 인증 Redis는 디스크 스냅샷과 AOF를 사용하지 않는다. 재시작·소실 시 재로그인한다. 이전 스냅샷으로 회전 상태를 되돌리는 복구를 하지 않는다. 비상 복구 시 MEMBER_TOKEN_NAMESPACE 버전을 바꿔 이전 연결이 되살아나지 않게 한다.

## 보관·무결성·회전

Access Token은 로그인/재발급 응답 JSON으로만 전달하고 프런트 메모리에 보관한다. API 요청은 Authorization: Bearer <access-token>이다. localStorage·sessionStorage·IndexedDB·서비스워커 캐시·URL·로그에 인증 토큰을 저장하지 않는다.

Refresh Token은 256비트 SecureRandom 비밀값과 회원/연결 UUID를 조합한 불투명 토큰이다. 서버에는 용도를 구분한 SHA-256 해시만 남긴다. JWT로 파싱하거나 회원 식별자 부분만으로 인증하지 않는다.

실서비스 쿠키는 __Host-IMHEAR_REFRESH: HttpOnly, Secure, SameSite=Strict, Path=/, Domain 없음이며 Max-Age는 남은 미사용 시간 이내다. __Host 접두어와 중복 쿠키 거절로 하위 도메인 쿠키 주입을 줄인다. 명시적 localhost 설정에서만 IMHEAR_REFRESH 및 Secure=false를 사용한다.

Refresh 요청마다 Lua 한 번으로 현재 해시 비교 → 이전 해시 사용 처리 → 새 해시 저장 → 미사용 만료 갱신을 수행한다. 사용한 토큰이 다시 들어오면 해당 연결 전체를 폐기해 새 Access Token도 즉시 거절한다. 임의의 잘못된 비밀값은 정상 연결을 폐기하지 않는다.

동일 토큰으로 동시 갱신하면 하나만 회전하고 나머지는 재사용으로 판단해 그 연결을 폐기한다. 클라이언트는 탭 내부 단일 Promise와 탭 간 조정(Web Locks/BroadcastChannel 등)으로 갱신을 한 번만 실행해야 한다. 응답 유실 후 같은 Refresh Token을 자동 재전송하지 않는다. 회전 응답이 유실되면 새 로그인으로 복구한다.

## 서명과 키 교체

RS256만 허용한다. 공개/개인 RSA 키는 최소 3072비트이며 서로 일치해야 한다. 발급 키 kid와 공개 JWKS의 kid를 검사한다. 공개 JWKS에 개인키가 있거나 중복/알 수 없는 kid·알고리즘·키 크기이면 기동을 실패시킨다.

서명과 함께 typ=at+jwt, iss, 단일 aud, sub/sid/jti UUID, iat, nbf, exp, access TTL 상한을 검사한다. 시각 검증은 주입 Clock과 Spring validator로 일원화하며 기본 허용 오차는 0초다. 운영 서버는 시간 동기화가 필요하다. 토큰의 jku/x5u를 따라 외부 키를 가져오지 않고 설정된 공개 키만 사용한다. Google ID Token·Refresh Token·다른 서비스 JWT를 우리 API 인증으로 받지 않는다.

MEMBER_JWT_ISSUER, MEMBER_JWT_AUDIENCE, MEMBER_JWT_KEY_ID, MEMBER_JWT_PRIVATE_KEY_FILE, MEMBER_JWT_PUBLIC_JWKS_FILE을 배포 환경에서 주입한다. 개인키는 읽기 제한된 secret 파일로 제공하고 앱이 자동 생성하지 않는다.

키 교체는 새 공개 키를 모든 검증 서버에 먼저 배포 → 새 개인키/kid로 발급 전환 → 이전 토큰의 최장 TTL 경과 확인 → 이전 공개 키 제거 순서다. 현재 공개 키 집합은 기동 시 읽으므로 변경 후 재기동한다. 최대 8개 공개 키를 허용한다. 키 유출 시 이전 검증 키를 즉시 제거하고 필요하면 namespace 변경으로 전체 재로그인시킨다.

## 이전 비밀번호 API 계약 (호환 모드 전용)

모든 인증 쓰기는 먼저 GET /api/v1/auth/csrf로 CSRF 토큰을 받아 X-CSRF-TOKEN 헤더에 보낸다. CSRF는 HttpOnly·Secure·SameSite=Strict의 별도 __Host-IMHEAR_CSRF 쿠키와 검증한다. localhost는 IMHEAR_CSRF다. 이 쿠키는 로그인 증명이 아니다. 기존과 같이 상태 변경 요청의 CSRF 보호를 유지한다.

브라우저는 credentials: include를 사용한다. SameSite=Strict를 유지할 수 있게 프런트와 API를 같은 사이트에 배치하며 /api 동일 origin 프록시를 권장한다. 서로 무관한 도메인 배포에서는 이 쿠키 정책이 동작하지 않는다. 로그인·갱신·로그아웃에서는 CSRF 쿠키를 폐기하므로 다음 쓰기 전에 CSRF를 다시 받는다. 가입 이메일 인증은 CSRF 쿠키의 브라우저 증거에 결합한다. 전환 전 세션에 결합된 이메일 코드는 재발급해야 한다.

| 메서드·경로 | 요청·인증 | 성공 |
| --- | --- | --- |
| GET /api/v1/auth/csrf | 없음 | 200: headerName, token |
| POST /api/v1/auth/register | email, password, displayName, termsAccepted=true, privacyAccepted=true, investmentProfileConsent + CSRF | 202 빈 본문 |
| POST /api/v1/auth/email-verifications | email + CSRF | 202 빈 본문 |
| POST /api/v1/auth/email-verifications/confirm | token, password(확정) + 발급 브라우저 CSRF | 204 |
| POST /api/v1/auth/login | email, password + CSRF | 200 TokenResponse + Refresh 쿠키 |
| POST /api/v1/auth/refresh | Refresh 쿠키 + CSRF. 본문에 Refresh Token을 받지 않음 | 200 TokenResponse + 교체된 Refresh 쿠키 |
| GET /api/v1/members/me | Bearer Access Token | 200 MemberProfile |
| POST /api/v1/auth/logout | Refresh 쿠키 + CSRF | 204, 현재 연결 폐기·쿠키 삭제 |
| POST /api/v1/auth/logout-all | Bearer Access Token + CSRF | 204, 현재 회원 전체 연결 폐기 |

로그인·갱신 응답 예시는 다음과 같다. 실제 토큰/UUID를 문서에 기록하지 않는다.

    {
      "accessToken": "<access-token>",
      "tokenType": "Bearer",
      "expiresIn": 300,
      "expiresAt": "<UTC instant>",
      "refreshExpiresAt": "<UTC instant>",
      "sessionExpiresAt": "<UTC instant>",
      "member": {
        "id": "<member UUID>",
        "email": "<verified email>",
        "displayName": "<name>",
        "investmentProfileConsent": false
      }
    }

Refresh Token 원문은 JSON에 포함하지 않는다. expiresIn은 이 JWT의 발급 시각 기준 초이며 expiresAt이 최종 만료 시각이다. refreshExpiresAt은 미사용 만료, sessionExpiresAt은 연장되지 않는 절대 만료다.

로그인·refresh·logout에는 이전 Access Token 헤더를 보내지 않는다. 이 경로는 만료된 Access Token이 재발급을 막지 않게 Bearer 처리를 하지 않는다. logout-all은 예외로 유효한 Bearer가 필요하다. 개인 API는 Refresh 쿠키나 이전 IMHEAR_SESSION 쿠키만으로 접근할 수 없다.

401 이후 클라이언트는 갱신을 한 번만 조정해 시도하고 실패하면 메모리 토큰을 버리고 로그인으로 이동한다. 모든 401을 무한 재시도하지 않는다. 403 CSRF는 새 토큰 안내와 구분하며 금융 쓰기 요청을 자동 재실행하지 않는다.

## 회원·이메일 규칙

회원 정보·이메일 자격은 별도 JPA Entity다. 이메일은 ASCII 주소를 소문자로 정규화하고 바깥 공백을 제거한다. 비밀번호는 8~128자이며 trim하지 않는다. Argon2id는 salt 16바이트·결과 32바이트·메모리 19,456 KiB·반복 2·병렬도 1이다. 없는 이메일에도 더미 해시를 검증하며 해시 계산은 DB 트랜잭션 밖이다.

PENDING → ACTIVE는 이메일 확인 단계에서 비밀번호를 확정하며 전이한다. 인증 코드는 해시·회원·발급 세대·브라우저 증거·만료·사용 시각을 보관한다. 회원 → 코드 순으로 잠그고 소비·비밀번호 확정·활성화는 같은 MySQL 트랜잭션이다. 재발급은 이전 세대를 무효화한다. 미리 타인의 이메일로 등록한 비밀번호가 그대로 활성화되지 않게 한다.

가입/재발급은 계정 존재 여부와 관계없이 202를 반환한다. 기존 자격증명/동의를 덮어쓰지 않는다. MySQL의 uk_member_email 및 members.uk_member_email 제약만 확인된 중복으로 처리하고 다른 DB 오류는 내부 오류로 둔다.

필수 동의 시각을 보관하며 실제 약관 버전 관리 정책은 별도 확정 대상이다. 투자성향 미동의는 false만 보관하고 설문·자산 정보를 수집하지 않는다. SMTP는 DB 커밋 뒤 전송한다. 실패 시 PENDING 회원은 유지하고 재발급으로 복구한다. 메일 Outbox는 후속이다.

## 시도 제한·오류·복구

| 작업 | IP 제한 | 이메일 제한 |
| --- | --- | --- |
| 로그인 | 15분 50회 | 15분 10회 |
| 가입·재발급 | 각각 1시간 20회 | 각각 1시간 3회 |
| 이메일 코드 확인 | 15분 20회 | 없음 |
| CSRF 발급 | 15분 120회 | 없음 |
| Refresh·로그아웃 | 각각 15분 60회 | 없음 |
| 전체 로그아웃 | 1시간 10회 | 없음 |

IP 원문·이메일 대신 해시 키와 공유 Redis 원자적 카운터를 사용한다. X-Forwarded-For를 직접 신뢰하지 않으며 신뢰할 프록시 정책은 배포 시 설정한다.

| 코드 | HTTP | 행동 |
| --- | --- | --- |
| INVALID_REQUEST / MEMBER_INPUT_INVALID | 400 | 입력 확인 |
| EMAIL_VERIFICATION_INVALID | 400 | 코드 재발급 |
| AUTHENTICATION_FAILED | 401 | 이메일·비밀번호 확인 |
| AUTHENTICATION_REQUIRED | 401 | 로그인 |
| ACCESS_TOKEN_INVALID | 401 | 조정된 갱신 1회 또는 로그인 |
| REFRESH_TOKEN_INVALID / REFRESH_TOKEN_REUSED | 401 | 쿠키 삭제·새 로그인 |
| MEMBER_NOT_ACTIVE | 401 | 새 로그인, 해당 회원 연결 폐기 |
| CSRF_REJECTED / ACCESS_DENIED | 403 | CSRF·권한 확인 |
| AUTH_REQUEST_TOO_LARGE | 413 | 16 KiB 이하 요청 |
| AUTH_RATE_LIMITED / AUTH_SESSION_LIMIT | 429 | 대기 또는 기존 로그인 종료 |
| AUTH_SERVICE_UNAVAILABLE | 503 | 상태 확인 후 사용자 재시도 |
| INTERNAL_ERROR | 500 | traceId로 운영 조사 |

retryable=false, no-store, application/problem+json, traceId를 유지한다. JWT 서명·클레임 실패와 필터 401/403도 공통 writer를 사용한다. Redis 연결/timeout만 503으로 번역하고 구현·미분류 실패는 500이다. 인증 상태 저장소 장애 시 허용으로 폴백하지 않는다. API 응답 실패만으로 로그인/폐기가 확정됐다고 판단하지 않는다.

## 로컬 실행·검증

JDK 21·Docker Desktop을 준비한다.

    ./tools/member-local.ps1 Start
    ./tools/member-local.ps1 Test
    ./tools/member-local.ps1 Run

Start/Run은 로컬 키가 모두 없을 때만 JDK 도구로 var/auth-keys/private.pem·public.json을 생성한다. 기존 키는 덮어쓰지 않는다. 키 일부가 없으면 실패하며 자동 복구로 다른 키를 만들지 않는다. 앱 자체는 키를 생성하지 않는다. var와 .env.*는 Git·Docker 빌드 컨텍스트에서 제외된다.

수동 로컬 키 생성:

    java tools/GenerateMemberJwtKeys.java var/auth-keys local-active

MySQL 13316, Redis 16389, Mailpit SMTP 11035·메일함 http://127.0.0.1:18035를 사용한다. Docker 디스크 위치는 기존 Docker Desktop 설정을 따른다. 외부 메일은 운영 SMTP/TLS·발신 도메인 설정 후 검증한다.

Swagger http://127.0.0.1:8080/swagger-ui/index.html에서 CSRF 발급 → Authorize의 csrf에 붙여넣기 → 로그인 → 응답 accessToken을 Authorize의 accessToken에 입력한다. 로그인/갱신 후 csrf도 다시 발급해 갱신한다.

일반 실행의 member.enabled=false는 공개 시세·뉴스·공시 조회용이다. 개인 API를 개방하거나 서명 키를 임의 생성하지 않는다. 기존 세션 쿠키는 더 이상 인증에 사용하지 않는다.

## 검증할 보안 조건과 한계

실제 MySQL·Redis·메일 HTTP 흐름, 서명 위조/none/잘못된 iss·aud·typ·UUID·시각·수명 거절, 키 교체, 원자 회전·재사용·동시 갱신·사용자 격리·TTL·로그아웃·전체 폐기·Redis 소실을 검증한다. 테스트는 격리된 DB와 실행별 namespace를 사용한다. 반복 실행을 위해 해당 실행 소유 시도 제한 키만 정리하고 공유 Redis flush/DB truncate를 하지 않는다.

JWT의 서명은 무결성 검증이며 암호화가 아니다. payload에 개인정보·비밀번호·계좌·외부 API 비밀을 넣지 않는다. Bearer Token을 탈취하면 유효한 연결과 TTL 안에서 사용할 수 있으므로 HTTPS, 프런트 XSS 방어, 비밀 관리·감사가 필요하다. 키/인증 서버 전체가 침해되거나 외부 인프라가 잘못 구성된 상황까지 안전함을 보장하지 않는다. 주문은 별도의 사용자 승인·소유권 검증을 거쳐야 한다.

참고: Spring Security Resource Server JWT, Spring CSRF CookieCsrfTokenRepository, RFC 9700 §4.14.2, RFC 8725.

## 검증 기록 (2026-12-17)

| 검사 | 환경·명령 | 결과 |
| --- | --- | --- |
| 전체 회귀 | Windows JDK 21, 실제 MySQL·Redis·SMTP·격리 PostgreSQL, Maven verify | 297개 중 280개 실행 통과, 기존 시세/Kafka 환경 의존 17개 제외 |
| JWT·회원 검사 | domain.member의 실제 통합·암호·쿠키·구조 검사 | 51개, 실패/제외 없음 |
| Linux 이미지 | Dockerfile 내부 verify·최종 이미지 빌드 | 통과. 외부 인프라 없는 이미지 빌드에서는 통합 54개 제외 |
| 실제 패키지 | 로컬 생성 RSA 키 + 실행 JAR, 별도 loopback 포트 | 가입·메일 확인·로그인·Bearer 조회·쿠키만 접근 거절·회전·로그아웃 즉시 폐기 통과 |
| 키 보존 | 기존 키 폴더에 생성 도구 재실행 | 덮어쓰기 거절, 기존 개인키 해시 불변 |
| 실행 설정 | 로컬 Start, PowerShell 파서, compose/CI YAML 파서 | 통과 |

회원 검사 구성: 실제 HTTP/DB 17개, 실제 Redis 회전 8개, JWT 암호/클레임/키 9개, 토큰 경계 3개, 보안 API 7개, 순수 회원 규칙 4개, 시도 제한 2개, 계층 1개다. 원격 CI 성공은 로컬 검증과 별도이며 PR 실행 결과로 확인한다.

### 성능

localhost·동시성 1·준비 2회·측정 15회, 같은 실제 DB/Redis 환경의 최종 관측값이다.

| 시나리오 | p50 | p95 | 초기 확인 목표 |
| --- | --- | --- | --- |
| 로그인 | 79ms | 91ms | p95 1,500ms 미만 |
| Access Token 재발급 | 20ms | 23ms | p95 250ms 미만 |
| 현재 회원 조회 | 15ms | 16ms | p95 250ms 미만 |

이전 세션 구현의 참고 관측값은 로그인 p95 85ms·회원 조회 p95 25ms였다. JWT 서명·즉시 폐기 조회를 추가한 변경이며 서로 다른 실행 시점/배경 부하의 작은 차이를 성능 향상으로 주장하지 않는다. 이번 측정은 단일 사용자 초기 예산 확인이며 운영 동시성·대용량·HA 성능 검증은 별도다.

### 확인한 실패 경계

- Nimbus 기본 시스템 시각과 주입 Clock의 이중 검증을 피하고 서명 처리와 Spring의 필수 클레임/시각 validator를 명시적으로 분리했다. 만료·nbf·iat·필수 클레임 누락 거절을 검사한다.
- 폐기 저장소의 예외를 잘못된 토큰 형식과 함께 삼켜 성공으로 응답하지 않는다. 파싱 실패만 제한적으로 처리한다.
- Swagger의 security 배열은 OR이므로 logout-all의 Bearer와 CSRF를 같은 객체에 넣어 AND로 표현하고 실제 스키마를 검사한다.
- 인증 Redis는 회전 상태를 과거로 복원하지 않는다. HA/복구 방식을 변경할 때에는 상태 역행·재사용 차단·전체 재로그인 정책을 다시 검증한다.
- 로컬 도구는 초기화용 MySQL root 비밀번호를 애플리케이션 JVM에 전달하지 않는다. 런타임은 회원 전용 DB 계정을 사용한다.

## 인증 메일 디자인 (2026-12-17)

- 기존 ImHear 가로형 PNG 로고를 `mail/member/imhear-logo.png`에 포함한다. 원본은 frontend 디자인 자산 `design/logo-png/imhear-logo-horizontal.png`이다.
- `mail/member/email-verification.html`은 코발트 블루 `#1D4ED8`·딥 네이비 `#14253D`를 사용하는 UTF-8 HTML이다. 인증 코드는 복사 가능한 텍스트이며 15분 유효 시간과 가입 브라우저 안내를 표시한다.
- MIME `multipart/related` 안에 일반 텍스트·HTML 대안과 CID PNG를 제공한다. 외부 이미지·폰트·추적 픽셀을 요청하지 않는다. 이미지 대체 텍스트, 한국어 언어 설정, 장식용 테이블의 presentation 역할을 지정한다.
- 템플릿·로고는 발송기 생성 시 한 번 읽는다. 코드는 HTML 이스케이프 후 치환하며 제목·로그·외부 URL에 넣지 않는다. SMTP 발송은 기존과 같이 DB 트랜잭션 밖에서 수행한다.
- 검증: MIME 구조·UTF-8·실제 PNG·HTML 이스케이프·발송 실패 번역 검사, 실제 MySQL/Redis/Mailpit 가입·인증 회귀. Edge 기반 320px·600px 미리보기에서 로고 로딩과 가로 넘침 없음을 확인했다. Outlook/Gmail 및 실제 화면읽기 프로그램의 클라이언트별 렌더링은 별도 확인 대상이다.
- 성능 영향: Windows JDK 21, SMTP 네트워크 제외 메모리 직렬화, 동시성 1·준비 20회·측정 100회. 기존 텍스트 p50/p95 2.105/3.195ms·595B → HTML+로고 7.817/10.225ms·97,017B. 디자인 추가에 따른 비용이며 전체 API/실제 외부 SMTP 지연 측정값은 아니다. 인증·시세 조회 경로와 DB 쿼리는 변경하지 않았다.

### 실제 SMTP로 로컬 발송

`.env.auth.local`의 `MEMBER_MAIL_HOST`, `MEMBER_MAIL_PORT`, `MEMBER_MAIL_USERNAME`, `MEMBER_MAIL_PASSWORD`, `MEMBER_MAIL_FROM`, `MEMBER_MAIL_STARTTLS`를 설정하고 `Run`으로 재시작한다. STARTTLS 서버는 포트 587·`true` 조합을 사용한다. 발송 계정 비밀값은 로컬 설정에만 보관한다. `Test` 실행은 실제 SMTP 설정을 읽더라도 Mailpit의 고정 로컬 주소·포트와 무인증 설정으로 바꿔 테스트 메일의 외부 발송을 막는다. 별도 쉘에서 Maven을 직접 실행할 때도 통합 테스트에는 Mailpit 전용 설정을 사용한다.

### 비밀번호 최소 길이 변경 (2026-12-17)

회원가입·이메일 인증의 비밀번호 생성 기준을 8~128자로 변경했다. 로그인은 기존 비밀번호 해시 검증을 유지하며 8자 비밀번호로 정상 인증한다. 7·8·128·129자 경계, 7자 입력 시 계정 미생성·인증 코드 미소비, 실제 8자 가입→인증→로그인→내 정보 조회와 OpenAPI minLength/maxLength를 검증했다. `tools/member-local.ps1 Test`: 302개 중 273개 통과·기존 환경 의존 29개 제외. 같은 로컬 통합 검사의 15회 측정에서 로그인 p50/p95 86/102ms, 내 정보 14/22ms, 갱신 20/23ms로 기존 검사 예산을 충족했다. 해시 알고리즘·파라미터와 DB 스키마는 변경하지 않았다.
