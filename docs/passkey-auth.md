# 패스키 로그인과 이메일·비밀번호 가입 및 복구 (#34)

로그인 화면에서는 패스키를 먼저 안내한다. 이메일 확인과 비밀번호(8~128자)로 가입하며, 패스키를 등록하지 않아도 이메일과 비밀번호로 로그인할 수 있다.
가입 뒤 로그인·보안 설정에서 패스키를 선택 등록한다. 기기 PIN·패턴은 OS가 지원하는 패스키 잠금 해제 수단이며 서비스용 짧은 PIN을 만들지 않는다.
API 인증은 기존 RSA JWT + 회전형 Refresh 쿠키다. [JWT·TTL·키 교체 계약](member-auth.md)을 유지한다.
이전 비밀번호 인증 브랜치는 보존하며, 이 문서가 현재 가입 흐름의 기준이다.

## 흐름

| 작업 | 절차 |
| --- | --- |
| 회원가입 | 이메일 → 메일 링크/명시적 확인 → 비밀번호·필수 안내 동의 → 가입 완료·로그인 |
| 패스키 등록(선택) | 로그인·보안 → 현재 비밀번호 재확인 → OS 인증 → 첫 패스키 등록 |
| 패스키 로그인 | 이미 등록한 패스키로 인증. 얼굴·지문·PIN·패턴 중 제공 방식은 OS/브라우저 결정 |
| 이메일 로그인 | 이메일 + 비밀번호. 패스키 등록 여부와 무관 |
| 비밀번호 재설정 | 목적이 PASSWORD_RESET인 메일 확인 → 새 비밀번호 → 기존 로그인 전체 폐기 → 다시 로그인 |
| 기기 분실 복구 | 목적이 RECOVER인 메일 확인 + 보관한 복구 코드 → 대체 패스키 → 기존 패스키·코드·로그인 폐기 |
| 복구 코드 | 패스키 등록 후 보안 설정에서 사용자가 선택 발급. 가입/첫 패스키 등록에는 발급·표시하지 않음 |

비밀번호 재설정은 기존 패스키를 삭제·대체하지 않는다. 패스키가 이미 있으면 비밀번호만으로 다른 키를 추가할 수 없다.
기기 복구도 이메일 하나로 열지 않는다. 기존 동기화 기기·복구 코드가 모두 없으면 수동 본인확인 복구는 후속이다.
닉네임과 투자성향 정보 제공은 선택이다. 미동의 시 자산·설문 답변을 수집하지 않고 로그인으로 공유 증권계좌 권한을 부여하지 않는다.

## 계좌·주문 경계

SensitiveAccountFilter는 Bearer 검증 후 /api/v1/accounts 및 /api/v1/orders 하위 경로에서 서버 DB의 패스키 등록 상태를 확인한다.
미등록은 403 PASSKEY_REQUIRED다. 사용자 입력의 registered 플래그·로컬 설정을 신뢰하지 않는다.
등록 뒤 조회를 통과해도 실제 자원 소유권·공유 계좌 허용 사용자 검증은 각 API에서 별도로 해야 한다.

[모의 주문 초안 생성](order-drafts.md)은 본인 계좌에서만 허용한다. 그 외 계좌 변경·주문 쓰기는 작업 내용과 연결된 재인증이 아직 후속이므로 현재 403 PASSKEY_REAUTHENTICATION_REQUIRED로 차단한다.
이 필터를 통과했다고 주문을 체결하지 않는다. 후속 승인은 사용자/작업 ID/종목/수량/가격/버전/만료와 연결된 일회 WebAuthn 증거를 검증한 뒤 열어야 한다.
[모의계좌 조회](kiwoom-accounts.md)와 초안 생성은 자산을 예약하거나 주문을 전송하지 않는다.

## API

모든 쓰기는 GET /api/v1/auth/csrf로 받은 X-CSRF-TOKEN·쿠키가 필요하다. 등록/로그인/갱신 뒤 CSRF를 다시 받는다.

| 메서드·경로 | 입력·결과 |
| --- | --- |
| POST /api/v1/auth/passkeys/email | email, purpose=SIGNUP / PASSWORD_RESET / RECOVER → 202 |
| POST /api/v1/auth/passkeys/email/confirm | 메일 token → purpose/email + 10분 HttpOnly 권한 쿠키 |
| GET /api/v1/auth/passkeys/flow | 현재 브라우저의 확인 상태. 권한 없음/만료는 PASSKEY_FLOW_EXPIRED; 확인 전 대기는 FE가 대기 상태로 구분 |
| POST /api/v1/auth/password/signup | password(8~128), displayName(선택), termsAccepted/privacyAccepted=true, investmentProfileConsent=false 기본 → TokenResponse |
| POST /api/v1/auth/password/login | email/password → TokenResponse |
| POST /api/v1/auth/password/reset | PASSWORD_RESET 확인 쿠키 + password → 204, 기존 세션·현재 쿠키 폐기 |
| GET /api/v1/members/security/passkeys | Bearer → passwordEnabled/passkeyRegistered |
| POST /api/v1/members/security/passkeys/options | Bearer AND CSRF + 현재 password → 첫 패스키 등록 옵션 |
| POST /api/v1/members/security/passkeys/confirm | Bearer AND CSRF + ceremonyId/credential → 새 TokenResponse, 이전 로그인 폐기 |
| POST /api/v1/auth/passkeys/login/options, /login | 발견형 기기 로그인 옵션·서명 검증 |
| POST /api/v1/auth/passkeys/recover/options | RECOVER 확인 쿠키 + recoveryCode → 대체 등록 옵션 |
| POST /api/v1/auth/passkeys/register | ceremonyId/credential → authentication/recoveryCodes. 기기 복구/기존 패스키 전용 가입 호환 경로 |
| POST /api/v1/members/security/recovery-codes/options, /confirm | Bearer AND CSRF + 현재 패스키 재인증 → 코드 선택 발급/교체 |
| GET /api/v1/members/me | Bearer → 현재 회원 |
| POST /api/v1/auth/refresh, /logout | 기존 회전·폐기 계약 |

기존 passkeys/signup/options는 호환 경로이며 기본 UI에서 사용하지 않는다. 예전 /auth/register·/auth/login은 별도 legacy flag의 호환 API다.
Swagger는 계약 확인용이고, OS WebAuthn 생성/서명은 프런트에서 실행한다.

## 저장과 동시성

Controller → Service → Repository. 회원 전용 MySQL: 회원/동의, Argon2id 비밀번호 해시, Credential 공개키·카운터·백업/UV 메타데이터, 선택 복구 코드 SHA-256.
전용 Redis: 일회 이메일/가입 권한/challenge, Refresh 회전·폐기·요청 제한. 기존 DATA DB와 마이그레이션을 공유하지 않는다.
V4 테이블은 passkey_credentials / member_recovery_codes다. 생체정보·PIN·개인키는 저장하지 않는다.

해시 계산·SMTP는 DB 트랜잭션 밖에서 한다. 가입은 메일 소유 확인 후에만 회원을 만든다.
PasswordAccountService는 회원 잠금 아래 비밀번호 확정·토큰 발급을 처리하고, 로그인 때 해시 확인 이후 재설정이 끼어들면 이전 해시의 토큰 발급을 거절한다.
선택 등록은 발급 브라우저·회원·현재 비밀번호 해시 버전에 묶는다. 옵션 뒤 비밀번호 변경 시 해당 등록 증거는 무효다.
동일 회원의 복구·로그인·키 추가는 회원 → Credential 순서로 직렬화한다. MySQL/Redis는 분산 트랜잭션이 아니므로 부분 실패를 성공으로 폴백하거나 쓰기를 자동 재전송하지 않는다.

## 보안과 예외

- WebAuthn4J 0.31.8, ES256, attestation none. RP ID/정확한 Origin/challenge/UP/UV/서명/소유권/카운터·백업 상태를 검증한다.
- 발견형 userHandle은 필수 일치다. allowCredentials 재인증은 누락을 허용하되 값이 있으면 회원과 비교한다.
- 공개키는 라이브러리 구현 객체 대신 버전 DTO로 저장·복원한다. PIN/패턴 인증 선택은 서비스가 강제하지 않는다.
- 메일 링크 256비트·15분, 재발송 시 이전 링크 폐기, 명시적 POST에서 일회 소비. fragment는 라우터 초기화 전에 지운다. GET/미리보기로 소비하지 않는다.
- 확인 권한 10분, challenge 3분. Cookie는 HttpOnly/Strict, 운영 Secure/__Host/Domain 없음. Redis Lua는 용도·브라우저 결합과 소비를 원자 처리한다.
- 로그인 옵션/완료 각각 IP 15분 50회, 비밀번호 로그인은 이메일 15분 10회도 제한한다. verify IP 15분 20회; 메일 IP 1시간 20회·이메일 3회. 해시 키를 쓰고 본문은 16KiB 상한이다.
- 코드 발급을 선택하면 128비트 코드 8개를 한 번 표시하고 해시만 남긴다. 재발급은 현재 패스키 재인증·기존 코드/로그인 전체 폐기를 요구한다.
- 메일 응답은 가입 여부와 무관하게 동일하게 제공한다. 이메일 확인 뒤 업무 동작에 필요한 회원 상태는 별도 검사한다.
- 기존 키를 비밀번호 재설정만으로 교체하지 않는다. 일반 로그인 성공/패스키 등록 사실은 금융 작업 승인 증거가 아니다.
- 인증 응답 no-store. 비밀번호/코드/메일 원문은 로그·Agent·LLM·분석·PWA 캐시·클라이언트 영구 저장소에 전달하지 않는다.

| 코드 | HTTP | 다음 동작 |
| --- | --- | --- |
| MEMBER_INPUT_INVALID | 400 | 해당 입력 확인. 유효하지 않은 입력은 확인 권한을 소비하지 않음 |
| PASSKEY_FLOW_EXPIRED | 400 | 확인 전이면 대기 안내; 확인 후 만료라면 새 이메일로 재시작 |
| EMAIL_VERIFICATION_INVALID | 400 | 최근 링크 확인/메일 재요청 |
| AUTHENTICATION_FAILED | 401 | 이메일·비밀번호 확인 |
| PASSWORD_REAUTHENTICATION_FAILED | 401 | 현재 비밀번호 재확인 |
| PASSKEY_VERIFICATION_FAILED | 401 | 등록 기기로 재시도/기기 복구 |
| ACCOUNT_ALREADY_REGISTERED / PASSKEY_ALREADY_REGISTERED | 409 | 기존 로그인/기기 사용 |
| PASSKEY_REQUIRED | 403 | 보안 설정에서 선택 간편인증 등록 |
| PASSKEY_REAUTHENTICATION_REQUIRED | 403 | 작업 결합 재인증 후속 구현 전 금융 쓰기 차단 |
| AUTH_RATE_LIMITED | 429 | 자동 반복 없이 대기 |
| AUTH_SERVICE_UNAVAILABLE | 503 | 메일/인증 저장소 일시 장애; 안전한 수동 재진입 |

MemberError enum과 MemberApiError가 업무 코드/고정 한국어 문구/HTTP를 분리한다. 필터도 같은 ProblemDetail을 사용한다.
DB 영구·미분류 오류는 500, 분류된 일시 오류만 503이다. 내부 예외 원문은 응답하지 않는다.

## 로컬·검증

```powershell
./tools/member-local.ps1 Start
./tools/member-local.ps1 Run -Mailpit
./tools/member-local.ps1 Test
# 실제 브라우저 E2E 전용: 8081 / 테스트 DB / Redis 13 / 독립 제한 키 / Mailpit 강제
./tools/member-local.ps1 RunE2e
```

.env.auth.local은 추적하지 않는다. 일반 Run은 설정한 SMTP, Test/RunE2e는 Mailpit만 사용한다.
브라우저 주소는 http://localhost:5173이며 RP ID와 일치해야 한다. 배포는 단일 HTTPS origin /api 프록시와 실제 RP/Origin/메일 URL 설정이 필요하다.
MEMBER_PASSWORD_ENABLED=false는 **예전 등록 API**의 비활성 값이다. 새 /auth/password/*는 현재 이메일 확인 모듈과 함께 동작한다.
기존 호환 등록 API와 새 가입 API의 동시 활성화는 거절한다.

[검증 기록](evidence/passkey-auth-validation.md)에 실패·취소·재사용·동시성·성능과 한계를 남긴다.
실제 VoiceOver/TalkBack/NVDA·OS PIN/패턴·동기화 기기, 운영 HTTPS/SMTP, 수동 본인확인 복구·보안 변경 알림·주문 결합 재인증은 별도 후속이다.
참고: [FIDO 패스키](https://fidoalliance.org/passkeys/), [접근 가능한 인증](https://www.w3.org/WAI/WCAG22/Understanding/accessible-authentication-minimum.html).


### 중복 이메일 가입

이메일 소유를 확인한 뒤에만 SIGNUP flow 응답의 `alreadyRegistered`로 기존 가입 여부를 알린다. 확인 전 메일 요청 응답은 가입 여부와 무관하게 202를 유지한다. 기존 회원이면 비밀번호 입력 대신 로그인·비밀번호 찾기를 제공한다. 가입 제출 시 뒤늦게 409 `ACCOUNT_ALREADY_REGISTERED`가 발생해도 동일한 안내로 전환하고 가입 버튼을 제거한다.

서버는 확인 권한을 소모하기 전에 중복을 검사한다. 최종 저장 시 잠금·이메일 고유 제약의 재검사는 유지하며 기존 비밀번호·패스키를 변경하지 않는다. 중복 거절로 확인 권한의 TTL을 연장하거나 소모한 권한을 복원하지 않으며 가입 권한을 비밀번호 재설정 권한으로 전용하지 않는다.


### 비밀번호 찾기와 링크 오류

- 메일은 가입·비밀번호 재설정·간편인증 복구의 제목과 본문을 구분한다. 인증 권한의 목적도 각각 분리하며 제목 변경으로 권한을 전용하지 않는다.
- `POST /api/v1/auth/password/reset`: 유효한 PASSWORD_RESET 이메일 확인 권한 이후에만 계정 미가입을 404 `ACCOUNT_NOT_FOUND`로 안내한다. 확인 전에는 가입 여부와 관계없이 기존 400/202 계약을 유지한다.
- 미가입 거절은 확인 권한을 소비/연장하거나 계정·비밀번호를 만들지 않는다. 화면은 비밀번호 입력을 지우고 회원가입·다른 이메일로 찾기를 제공한다. 신규 가입에는 SIGNUP 이메일 확인을 별도로 요구한다.
- 소모·만료된 인증 링크의 확정 오류에서는 실패할 확인 버튼을 제거하고 새 메일 요청 링크에 포커스를 옮긴다. 네트워크·일시 장애는 확정 무효와 구분하며 자동 재전송하지 않는다.


## 최종 제출 대상 바인딩 (2026-12-18 리뷰 반영)

이메일 확인/flow 응답의 `verificationId`는 화면에서 확인한 이메일·용도를 식별하는 무작위 43자 값이다. 인증을 대신하는 bearer token이 아니며, 서버의 HttpOnly 확인 쿠키도 반드시 필요하다. 프런트는 화면을 구성한 응답의 값을 메모리에 보관하고 **가입·비밀번호 재설정 요청에 필수로 제출**한다. URL·영구 저장소에 넣지 않는다.

서버는 쿠키로 읽은 상태의 verificationId·용도를 제출 값과 비교한 다음 비밀번호 해시 계산/변경과 확인 권한 소비를 진행한다. 이메일·회원 ID는 해당 불변 상태에서만 결정한다. Redis consume도 같은 식별자를 비교해 다른 확인 권한을 소모하지 않는다. 다른 탭에서 쿠키가 바뀌면 409 `EMAIL_VERIFICATION_CONTEXT_MISMATCH`로 거절하며 현재 다른 탭의 권한이나 두 계정의 비밀번호를 바꾸지 않는다.

프런트는 불일치 시 비밀번호·이전 입력/선택 동의를 초기화하고, 원래 이메일이 남아 있는 이메일 확인 화면으로 돌아간다. 현재 쿠키의 다른 이메일로 자동 재제출하지 않는다. 새 메일 확인은 사용자의 명시적 행동이다.

식별자가 없는 기존 확인 권한은 400 PASSKEY_FLOW_EXPIRED로 새 확인을 요구한다. 식별자가 빠진 최종 요청은 입력 검증에서 거절한다. 기존 클라이언트를 허용하는 약한 폴백을 두지 않았으므로 backend #35와 frontend #43을 함께 배포하고 기존 열린 가입/복구 화면은 새로 시작해야 한다. MySQL 마이그레이션 추가는 없고 Redis 확인 상태의 기존 binding 필드를 사용한다.

API 변경:
- `POST /api/v1/auth/passkeys/email/confirm`, `GET /api/v1/auth/passkeys/flow`: 응답에 verificationId 추가.
- `POST /api/v1/auth/password/signup`: 기존 password/동의와 함께 verificationId 필수.
- `POST /api/v1/auth/password/reset`: password와 verificationId 필수.
- Swagger에서도 확인 응답의 verificationId를 최종 요청에 입력한다.
