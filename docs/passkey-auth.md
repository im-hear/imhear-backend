# 패스키 회원가입·로그인·복구 (#34)

최신 develop d3407cb에서 별도 구현했다. 이전 이메일·비밀번호 작업 브랜치는 보존한다.
패스키가 기본 인증이며, 로그인 후 API 인증은 기존 RSA JWT + 회전형 Refresh Token을 유지한다.
토큰 저장·TTL·키 교체 계약은 [회원 토큰 관리](member-auth.md)를 따른다.

## 사용자 흐름

- 가입: 이메일 입력 → 메일 링크 → 명시적 이메일 확인 → 필수 안내 동의 → 기기 패스키 등록 → 복구 코드 보관 → 홈.
- 로그인: 패스키 버튼 → OS 기기 인증 → 홈. 이메일·비밀번호 입력은 없다.
- 복구: 이메일 확인 + 보관한 복구 코드 → 새 패스키 등록 → 새 복구 코드 발급. 기존 패스키·코드·모든 로그인 연결을 폐기한다.
- 복구 코드 재발급: 로그인·복구 관리 → 현재 패스키 재인증 → 새 코드. 기존 코드·로그인 연결을 폐기하고 현재 브라우저에 새 토큰을 발급한다.
- 패스키·복구 코드를 모두 잃은 경우 이메일만으로 인증을 우회하지 않는다. 수동 본인확인 복구는 미구현이다.

가입 전 MySQL 회원을 만들지 않는다. 닉네임은 선택이고, 투자성향 정보 제공은 기본 미동의다.
미동의 사용자의 자산·설문 답변을 수집하지 않는다. 로그인으로 증권계좌·주문 권한을 부여하지 않는다.
개발 화면의 서비스/개인정보 안내는 운영용 법률 문서를 대신하지 않는다.

## 계층과 저장

Controller → Service → Repository. 순수 이메일/토큰 값 객체는 domain에 두며 Repository가 Service를 참조하지 않는다.

| 저장소 | 소유 데이터 |
| --- | --- |
| 회원 전용 MySQL | 회원·동의 시각, Credential ID, 공개키·서명 카운터·UV/백업 메타데이터, 복구 코드 SHA-256 해시 |
| 인증 전용 Redis | 이메일 확인·가입/복구 권한·WebAuthn 일회 challenge, 토큰 회전·폐기·시도 제한 |
| 브라우저 | 메모리의 Access JWT, HttpOnly Refresh/가입 권한 쿠키, OS/패스키 제공자가 관리하는 개인키 |

V4 Flyway는 회원 전용 DB에 passkey_credentials/member_recovery_codes를 추가한다. DATA MySQL/PostgreSQL은 변경하지 않는다.
복구/로그인 시 회원 → Credential 순서로 잠그고 서명 카운터 갱신과 토큰 발급을 짧은 회원 트랜잭션에서 직렬화한다.
메일은 DB 트랜잭션 밖에서 발송한다. Redis·MySQL은 분산 트랜잭션이 아니므로 부분 실패 시 성공으로 폴백하지 않고 재인증한다.
WebAuthn4J CredentialRecord 구현 객체를 직접 직렬화하지 않고 버전 있는 공개키·카운터 DTO로 보관한다.

## 보안 계약

- WebAuthn4J 0.31.8.RELEASE / ES256. attestation=none으로 제조사 신뢰 증명은 요구하지 않고, RP ID·정확한 Origin·challenge·UP·UV·서명·소유권·카운터/백업 상태를 서버에서 검증한다.
- 사용자 검증은 required다. 지문 전용으로 강제하지 않으며 PIN·얼굴 등 OS가 제공하는 수단을 쓴다. 서버는 개인키·음성 생체정보·지문·PIN을 받지 않는다.
- 발견형 로그인에는 userHandle 일치를 필수 검사한다. 현재 회원 allowCredentials를 사용하는 재인증은 누락을 허용하되 값이 있으면 반드시 회원과 비교한다.
- 이메일 비밀값 256비트, 유효 15분. 재발송 시 이전 링크 무효. fragment로 전달하고 앱 시작 전에 URL에서 제거한다. GET이나 메일 미리보기는 링크를 소비하지 않는다.
- 확인 후 HttpOnly·SameSite=Strict 가입/복구 쿠키 10분. 운영은 Secure·__Host prefix·Domain 없음. WebAuthn challenge 3분, 난수 ID·용도·발급 브라우저에 결합한다.
- Redis Lua로 일회 소비한다. 잘못된 브라우저 요청은 정상 사용자의 challenge를 소진하지 않는다. 회원·복구 용도를 바꾸어 재사용할 수 없다.
- 복구 코드는 128비트 8개를 한 번 표시하며 SHA-256만 영속화한다. 복구 성공/재발급은 나머지 코드를 모두 교체한다.
- 복구 메일 요청은 가입 여부와 무관하게 동일 202 및 메일 흐름을 제공한다. 이메일을 확인해도 복구 코드 없이는 새 기기를 등록할 수 없다.
- 로그인 options/완료 각각 IP 15분 50회, verify IP 15분 20회, signup-mail/recovery-mail IP 1시간 20회·이메일 3회. 해시 키를 쓰며 요청 본문은 16KiB 상한이다.
- Access 5분, Refresh 미사용 30분, 절대 8시간. Refresh 재사용·로그아웃·복구 후 기존 JWT도 Redis에서 거절한다. 상세는 회원 토큰 계약 참조.
- 인증 쓰기는 CSRF 필수다. 비공개 재발급 options/confirm은 Bearer AND CSRF를 모두 요구하며 OpenAPI도 AND로 표시한다.
- 성공/실패 응답은 no-store. 인증 토큰·복구 코드·메일 원문을 Agent/LLM·분석 로그·PWA 캐시에 전달하지 않는다.

## API

먼저 GET /api/v1/auth/csrf로 X-CSRF-TOKEN과 쿠키를 받는다. 아래 쓰기 요청은 해당 헤더·쿠키를 함께 보낸다.

| 메서드·경로 | 입력 / 결과 |
| --- | --- |
| POST /api/v1/auth/passkeys/email | email, purpose=SIGNUP 또는 RECOVER → 202 |
| POST /api/v1/auth/passkeys/email/confirm | token → purpose/email + 한시적 HttpOnly 권한 쿠키 |
| GET /api/v1/auth/passkeys/flow | 현재 확인된 purpose/email. 만료는 400 |
| POST /api/v1/auth/passkeys/signup/options | displayName(선택), termsAccepted=true, privacyAccepted=true, investmentProfileConsent=false 기본 → ceremonyId/publicKey |
| POST /api/v1/auth/passkeys/recover/options | recoveryCode → 새 등록 옵션 |
| POST /api/v1/auth/passkeys/register | ceremonyId, credential(WebAuthn 표준 JSON) → authentication(TokenResponse), recoveryCodes[8] |
| POST /api/v1/auth/passkeys/login/options | 빈 객체 → 발견형 인증 옵션 |
| POST /api/v1/auth/passkeys/login | ceremonyId, credential → TokenResponse + Refresh 쿠키 |
| POST /api/v1/members/security/recovery-codes/options | Bearer+CSRF → 현재 회원의 재인증 옵션 |
| POST /api/v1/members/security/recovery-codes/confirm | Bearer+CSRF, ceremonyId/credential → 새 authentication/recoveryCodes |
| GET /api/v1/members/me | Bearer → 회원 정보 |
| POST /api/v1/auth/refresh, /logout | 기존 회전·폐기 계약 |

등록/로그인/갱신 성공 후 CSRF 쿠키가 교체되므로 다음 쓰기 전에 다시 받는다.
Swagger는 API 계약 확인용이다. 브라우저 WebAuthn 생성/서명은 프런트의 localhost 화면에서 실행한다.

| 오류 코드 | HTTP | 의미 |
| --- | --- | --- |
| PASSKEY_FLOW_EXPIRED | 400 | 한시 권한/challenge 만료·소비·용도 불일치 |
| PASSKEY_VERIFICATION_FAILED | 401 | Origin·서명·UV·소유권 등 검증 실패 |
| PASSKEY_ALREADY_REGISTERED | 409 | Credential 중복 |
| ACCOUNT_ALREADY_REGISTERED | 409 | 이메일 확인 후 이미 활성인 가입 확인 |
| RECOVERY_PROOF_INVALID | 400 | 이메일과 복구 코드 조합 불일치 |
| AUTH_RATE_LIMITED | 429 | 요청 제한 |
| AUTH_SERVICE_UNAVAILABLE | 503 | 일시 인증 저장소/메일 장애 |

MemberError enum은 업무 코드, MemberApiError는 한국어 고정 문구/HTTP 매핑이다. SQL·암호 검증 상세는 응답하지 않는다.
알 수 없는 내부 오류는 기존 global 처리기의 500을 유지한다.

## 로컬 실행

JDK 21과 Docker를 준비하고 tools/member-local.ps1 Start → Run을 실행한다.
.env.auth.local은 추적하지 않으며 설정 예시는 .env.example을 따른다. Run -Mailpit은 외부 메일 대신 로컬 수신함을 쓴다.
프런트는 http://localhost:5173을 사용한다. 127.0.0.1은 RP ID localhost와 다르므로 패스키 화면 주소로 쓰지 않는다.

```powershell
./tools/member-local.ps1 Start
./tools/member-local.ps1 Run -Mailpit
# 자동 테스트: 별도 imhear_member_test / Redis DB·namespace 사용, 메일은 항상 Mailpit
./tools/member-local.ps1 Test
# 프런트 실제 API 테스트 전용: 8081 / 테스트 DB / Redis 13 / Mailpit / 별도 제한 키
./tools/member-local.ps1 RunE2e
```

운영은 같은 HTTPS origin의 역방향 프록시 /api를 사용하고 MEMBER_COOKIE_SECURE=true,
MEMBER_PASSKEY_RP_ID, MEMBER_PASSKEY_ORIGIN, MEMBER_FRONTEND_URL을 실제 단일 도메인에 맞춘다.
RP ID가 바뀌면 기존 패스키를 그대로 사용할 수 없다. DB/Redis/키 파일의 비밀값은 secret 주입한다.

기본은 MEMBER_PASSWORD_ENABLED=false, MEMBER_PASSKEYS_ENABLED=true. 이전 비밀번호 API는 이중 활성화를 거절하며,
호환 검증 때만 password=true/passkeys=false로 켠다. 기존 인증 브랜치를 기본 가입 UI에 섞지 않는다.

## 검증과 후속

실제 서명·MySQL/Redis/Mailpit 검증과 브라우저 가상 인증기로 가입/로그인/복구/재발급을 확인한다.
Origin/challenge/UV/서명/카운터·재사용·다른 브라우저·메일 재발송·기존 자격 폐기를 검사한다.
결과는 [검증 기록](evidence/passkey-auth-validation.md)을 참조한다.

실제 iOS VoiceOver/Android TalkBack/NVDA, Face ID/PIN·동기화 패스키, 운영 HTTPS·SMTP 배달성은 별도 검증한다.
소셜 로그인, 추가 패스키 관리, 기기 변경 보안 알림, 주문 내용에 결합한 단계 상승 인증, 수동 본인확인 복구는 미구현이다.
[WebAuthn4J](https://webauthn4j.github.io/webauthn4j/en/), [접근 가능한 인증](https://www.w3.org/WAI/WCAG22/Understanding/accessible-authentication-minimum.html)을 참고했다.
