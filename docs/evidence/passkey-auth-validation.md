# 패스키 인증 검증 (2026-12-17)

대상: backend feat/#34-passkey-auth (동작 코드 995341c), frontend feat/#42-passkey-auth.
Windows 11 / JDK 21.0.13.1 / Node 26.13.1 / Docker Desktop. 실제 사용자·증권계좌·외부 SMTP는 자동 검사에서 사용하지 않았다.

## 기능·회귀

| 실행 | 결과 |
| --- | --- |
| JDK 21 spotless:apply + clean, tools/member-local.ps1 Test | Maven verify 성공, 313개 중 284 통과·29 환경 의존 제외, 실패/오류 0 |
| PasskeyVerifierTests | 실제 P-256 서명·공개키 저장/복원, Origin/challenge/UV/위조/카운터·설정 검증 |
| PasskeyIntegrationTests | 실제 MySQL/Redis/Mailpit: 가입·로그인·복구·재발급, 이메일 재발급/한 번 사용, 만료/브라우저 결합/용도, JWT·이전 키·코드 폐기, 복구 계정 존재 비노출, OpenAPI Bearer AND CSRF |
| docker build -t imhear-backend:passkey-local . | Linux JDK 21 빌드 성공. Docker 내부 verify 313개 중 251 통과·62 인프라 의존 제외 |
| FE 실제 Spring + CDP WebAuthn | 8/8 통과. 별도 성능 모드에서도 가입→로그인→복구 코드 재발급→복구→이전 패스키 거절 통과 |

29개 제외에는 별도 시세/문서 파이프라인 환경 검사가 포함된다. Docker 내부는 외부 DB/Redis를 연결하지 않아 회원 통합 검사를 추가 제외한다.
MySQL의 회원/메일·MySQL/Redis 통합 검증은 호스트 전용 테스트 DB와 이름 공간에서 수행했다.
실행 원본은 추적하지 않는 var/passkey-final-verify.log, var/passkey-docker-build.log 및 FE var/passkey-auth-e2e-v2.log에 남겼다.

## 성능

새 기능이므로 비밀번호 로그인 대비 개선으로 해석하지 않는다.
제안 목표: 로컬 동시성 1에서 로그인 서명 검증 POST p95 < 500ms. 운영 SLO는 별도다.

- FE에서 AUTH_PERFORMANCE=1 npm run test:auth -- --grep 'real signup' 실행.
- Spring 실제 MySQL/Redis, Edge 가상 내부 인증기, Vite localhost 프록시, 준비 2회·측정 12회.
- Playwright request timing의 responseEnd - requestStart. 이메일·OS 사용자 대기·옵션 발급·화면 렌더링 시간은 제외한다.
- POST /api/v1/auth/passkeys/login p50 87.108ms / p95 183.914ms, 12회 오류 0. 제안 로컬 예산 이내.
- 전체 API 처리량·다중 사용자 경합·장시간 메모리/CPU·운영 네트워크·실기기 잠금 해제 지연은 측정하지 않았다.
- 원본: FE var/passkey-performance.log. 토큰·코드·개인키를 출력하지 않고 집계만 출력한다.

## 해결한 문제

1. Boot Jackson과 버전이 맞는 WebAuthn4J 0.31.8을 사용했다. 라이브러리 CredentialRecordImpl 직접 역직렬화 대신 버전 DTO와 AttestedCredentialDataConverter로 공개키·카운터를 복원한다. 저장 후 실제 서명 검증을 회귀 검사한다.
2. 가상 인증기 fixture에도 ES256 알고리즘을 명시하고 실제 CBOR attestation을 만든다. 문자열 모방으로 암호 검증을 우회하지 않는다.
3. 복구와 기존 자격 로그인이 경합하지 않도록 회원 잠금 아래 토큰 발급/폐기를 직렬화한다.
4. 허용 Credential을 지정한 재인증에서 userHandle이 생략될 수 있어, 발견형 로그인과 분리한다. 제공된 값은 두 경우 모두 소유 회원과 비교한다.
5. 순수 난수/해시 도구를 service에서 domain으로 이동해 Repository → Service 역참조를 없앴다. ArchUnit 기준을 완화하지 않았다.
6. 기본 password/passkey 동시 활성화를 거절하고, 자동 테스트 SMTP는 Mailpit로 강제해 실제 이메일 설정이 테스트에 섞이지 않게 했다.

## 미검증·후속

실제 VoiceOver/TalkBack/NVDA·OS 생체인증/PIN·동기화 패스키, 운영 HTTPS/프록시·다중 노드·SMTP 배달성은 별도 확인한다.
소셜 OAuth, 추가 패스키 관리, 기기 변경 알림, 수동 본인확인 복구, 주문 내용 결합 재인증은 이번 구현에 포함하지 않는다.
운영 이용약관·개인정보 문서는 확정 전이며 UI는 개발용 안내다. 자동 검사로 보안 무결성을 보장한다고 주장하지 않는다.

전용 브라우저 서버는 tools/member-local.ps1 RunE2e로 실행한다. DB와 Redis 13·요청 제한 키를 격리하고 메일을 Mailpit로 강제한다. 반복 수동 실행에서 일반 로컬 서버의 요청 제한 카운터를 공유하지 않는다.

최종 브라우저 재검사: FE var/passkey-auth-complete.log, 8/8 통과. 격리 전환 후 한 검사에서 MySQL commit 응답의 5초 읽기 timeout으로 500이 발생했고, 코드 변경 없는 단일 경로 및 전체 재검사가 통과했다. 해당 쓰기를 자동 재시도하지 않으며 운영 DB I/O와 commit 결과 미확인 상태는 별도 관측이 필요하다.
