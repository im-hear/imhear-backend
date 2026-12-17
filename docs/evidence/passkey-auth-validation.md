# 이메일 기본 가입·선택 패스키 검증 (2026-12-17)

최종 동작 코드: 806289b / e83a85a. 프런트 0be1c3c와 연결한다.
패스키 필수 가입에서 이메일·비밀번호 기본 가입 + 선택 간편인증으로 변경한 검증이다.

## 환경·결과

Windows 11, JDK 21.0.13.1, MySQL 8.4, Redis, Mailpit. 테스트 DB와 Redis 이름 공간을 사용하며 실제 증권계좌·외부 SMTP를 호출하지 않았다.

| 실행 | 결과 |
| --- | --- |
| spotless:apply clean → tools/member-local.ps1 Test | Maven verify 성공, 총 319개: 290 통과·기존 환경 의존 29 제외, 실패/오류 0 |
| PasskeyIntegrationTests | 11개 통과. 기존 기기 검증 + 비밀번호 가입/로그인, 선택 키 등록, 재설정 후 기존 토큰 폐기·기존 키 유지, 금융 경로 사전 조건 |
| SensitiveAccountFilterTests | 2개 통과. 인증 미기동 시 안전한 503, 익명 요청의 기존 401 경로 유지 |
| Docker Linux build | imhear-backend:optional-passkey-local 이미지 성공. 내부 verify 319개 중 253 통과·외부 인프라 의존 66 제외 |
| 실제 Spring + Edge 가상 WebAuthn | 최종 8/8 통과. 비밀번호 가입/로그인, 선택 등록 취소/재시도, 선택 코드 발급, 비밀번호/기기 복구, 이전 키 거절 |

원본은 추적하지 않는 var/optional-final-verify.log, var/optional-auth-docker.log 및 FE var/optional-final-auth-stable.log다.
검증되지 않은 파이프라인 환경 제외를 통과로 계산하지 않는다.

## 확인한 실패 경계

- 이메일 확인 쿠키 없이 가입 400, 7자 비밀번호/필수 미동의 400이며 확인 권한은 소비하지 않는다. 8자 가입은 성공하고 패스키·코드를 요구하지 않는다.
- 잘못된 이메일/비밀번호는 동일 401. Argon2id dummy hash를 사용하고 회원 잠금 아래 현재 해시가 확인 당시 해시와 같은지 재검사한다.
- 선택 키 등록은 Bearer/CSRF·현재 비밀번호·발급 브라우저·회원·일회 challenge를 검사한다. 다른 브라우저는 정상 challenge를 소진시키지 않는다.
- 새 키 등록 후 이전 로그인은 401이고 비밀번호 로그인은 유지한다. 최초 등록에 복구 코드를 생성/반환하지 않는다.
- 비밀번호 재설정은 PASSWORD_RESET 용도만 받는다. 기존 로그인은 폐기하고 기존 패스키는 유지한다. 비밀번호만으로 기존 키를 교체하는 등록은 409다.
- 기존 Origin/challenge/UV/서명/userHandle/카운터·복구 코드·재사용·만료 검사를 유지한다. 공개키 직렬화/복원도 실제 서명으로 확인한다.
- /accounts·/orders는 미등록 시 403 PASSKEY_REQUIRED다. 등록 후에도 금융 쓰기는 행위 결합 재인증 구현 전 403 PASSKEY_REAUTHENTICATION_REQUIRED로 차단한다. 실제 계좌/주문 API의 소유권 검증 완료를 뜻하지 않는다.
- 필터의 오류도 공통 ProblemDetail/no-store 계약을 쓰고 내부 DB 오류를 입력 오류로 바꾸지 않는다.

## 성능

새 비밀번호 로그인 경로의 로컬 예산은 기존 비밀번호 검사와 같은 p95 1,500ms 미만이다.
실제 MySQL/Redis/Mailpit, 동시성 1, 준비 2회 + 측정 6회. HTTP helper의 CSRF GET + password/login POST 전체 왕복이며 메일 전송은 제외한다.
최종 p50 77ms / p95 114ms, 오류 0. 예산 이내이며 운영 SLO·다중 사용자 성능으로 해석하지 않는다.
키 등록 상태는 member_id 인덱스의 exists 조회다. 실제 금융 조회/주문 처리량·운영 DB 증가·장기 CPU/메모리는 미측정이다.

## 검증 중 수정한 사항

새 금융 경로 테스트 helper가 Bearer를 members 경로에만 넣어 주문 경로에서 401을 받았다. 실제 인증 조건에 맞게 helper를 확장하고 등록/재인증의 403을 확인했다.
한 차례 같은 checkout에서 Maven 검증이 겹쳐 target 산출물이 바뀌며 무관한 MVC 테스트도 실패했다. 실행을 분리하고 clean부터 순서대로 verify를 다시 통과시켰다. 검증 기준을 완화하지 않았다.
브라우저 테스트는 일반 SMTP dev를 재사용하지 않고 전용 8081 프록시를 직접 띄운다. 반복 검사 한도에 도달하면 격리된 Redis 13의 E2E 제한 키만 초기화하거나 RunE2e를 재시작한다. 운영/일반 로컬 제한은 바꾸지 않는다.

## 미검증·후속

실제 VoiceOver/TalkBack/NVDA·OS PIN/패턴/생체인증·동기화 패스키, 운영 HTTPS/프록시·SMTP 배달성은 별도 확인한다.
추가 기기 관리·기기 변경 알림·수동 본인확인 복구·소셜 OAuth·금융 작업 내용 결합 재인증은 후속이다.
운영 약관/개인정보 문서는 확정 전이며 자동 검사만으로 모든 예외·보안 무결성을 보장한다고 주장하지 않는다.


## 2026-12-17 중복 가입 → 확인 만료 연쇄 오류 수정

- 원인: 이메일 소유 확인 flow를 먼저 소비한 뒤 중복 회원 검사에서 409를 반환했다. 같은 버튼을 다시 누르면 소모한 flow 때문에 400 `PASSKEY_FLOW_EXPIRED`가 발생했다.
- 수정: 일회 권한 소비 전 중복 사전 검사, 최종 잠금·고유 제약 재검사는 유지. 소유 확인 뒤에만 flow의 `alreadyRegistered`로 UI 분기한다. 확인 전 요청은 동일 202이며 flow/인증 목적·TTL은 바꾸지 않는다.
- 실제 MySQL/Redis/Mailpit 검사: 같은 확인 권한의 가입 요청 2회 모두 409, 사이 flow 조회는 200, 회원 ID 동일, 새로 입력한 비밀번호는 로그인 401·기존 비밀번호는 200. 기존 1회성·만료·복구 검사를 함께 유지했다.
- `tools/member-local.ps1 -Action Test`: 최종 Maven verify 성공, 총 320개 중 291개 통과·환경 조건 제외 29개, 실패/오류 0. PasskeyIntegrationTests 12개 모두 통과. 원본 `var/duplicate-final-verify.log`.
- 최초 실행은 전체 테스트 통과 뒤 Windows의 실행 중 JAR 잠금으로 repackage가 실패했다. 해당 로컬 서버만 중지하고 verify를 다시 통과시켰다. 실행용 JAR는 ignored var/local-runtime으로 복사하여 이후 빌드 파일을 잠그지 않게 했다.
- 추가 비용은 이메일 인덱스를 이용한 소유 확인 뒤 회원 조회다. 미확인 이메일 존재 여부 조회는 추가하지 않았다. 기존 로그인 측정(동시성 1, 준비 2회·측정 6회, CSRF GET+로그인 POST)은 이전 p50/p95 77/114ms → 이번 73/80ms, 오류 0·p95 예산 1,500ms 이내다. 로컬 편차이며 개선 효과로 해석하지 않는다. 중복 가입 경로의 운영 부하·분산 경합은 별도 미측정이다.


## 전체 이메일 인증 흐름 후속 점검

[2026-12-17 실제 사용자 흐름 검증](email-password-journey.md)에 미가입 비밀번호 찾기·소모 링크·메일 목적 수정과 최종 결과를 기록했다.


## PR 리뷰 후속 검증

[2026-12-18 Docker·세션·다중 탭 검증](2026-12-18-auth-review.md)을 함께 확인한다.
