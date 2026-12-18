# 2026-12-18 · 인증 결함 재발 방지와 CI

## 변경

AGENTS.md·개발 지침·PR 템플릿을 [회귀/CI 기준](../engineering/quality-gates.md)으로 연결했다. 구현 전 보호 조건과 실패 순서를 정하고, 부분 검사와 전체 완료를 구분한다. 금융 정합성·무결성·멱등성·신뢰성은 기법의 이름이 아니라 실패 시 보장 조건/실행 증거로 설명한다. 아직 없는 주문/원장/Outbox 보장을 구현 실적으로 쓰지 않는다.

양쪽 CI는 quality + auth-regression + 최종 check다. auth-regression은 상대 저장소의 고정 SHA와 현재 PR을 조합하고 실제 Docker Nginx/Spring/MySQL/Redis/Mailpit을 사용한다. 기존 기본 check 이름을 최종 집계로 유지하며 어느 하위 작업도 생략·실패·취소되면 실패한다. 새 integration 작업에 운영 secret·외부 SMTP·쓰기 GitHub 토큰을 전달하지 않는다. 공식 Actions는 고정 SHA로 사용한다.

## 이번 실행 증거

- Windows Docker Desktop + Edge, FE 9668894 / BE 994ddd7 위 작업 변경 상태(frontendDirty/backendDirty=true)에서 검사했다. 최종 커밋의 Linux 결과는 연결 PR Actions에서 별도로 확인한다.
- `node tools/run-auth-ci.mjs <frontend> <backend>` + AUTH_MAILPIT_PORT=18036: 실제 Docker 인증 **12/12**, 두 탭 **2/2** 통과, skip/retry 0. 전체 도구 실행 약 137초(빌드 캐시 있음), 인증 묶음 35.5초, 다중 탭 32.3초. 생성한 컨테이너·키 볼륨·네트워크를 정리했다. 기존 DB/SMTP는 보존했다.
- CSRF 조회를 포함한 실제 Docker 비밀번호 로그인: 워밍업2/표본6/동시성1, p50 70ms/p95 85ms, 오류0, 기존 로컬 예산1500ms 이내. 환경·캐시가 달라 과거 결과 대비 성능 개선이라고 주장하지 않는다. 운영 부하/SLO 측정이 아니다.
- FE `npm test`: 242 통과, 기존 2 생략. 새 Node gate 검사 3 통과. lint·format·typecheck 통과. Docker 빌드에서 Vue 타입 검사 및 실제 Nginx 구문 검사를 수행했다.
- 기존 FE CI 실패를 포함한 접근성/전체 읽기/세션 UI 관련 검사 20/20 통과(39.7초). 전체 일반 E2E·PWA는 새 Linux CI에서 별도로 실행한다.
- BE 결과 감시 도구 unittest 2 통과. 기존 실제 저장소 결과의 PasskeyIntegration17/MemberIntegration18/RefreshGrantStore8(모두 skip0)을 감시기가 통과시켰다. 새 원격 CI에서는 Maven verify 직후 새 결과를 다시 확인한다. 문서·CI 도구 이외의 Spring 업무 코드는 이번에 변경하지 않았다.
- actionlint1.7.12(공식 릴리스 SHA256 확인)로 양쪽 ci.yml 문법·의존성 검사 통과. 로컬 shellcheck/pyflakes 검사는 수행하지 않았다.

## 실패를 확인한 검사

- 내부 전용(--internal) Docker 네트워크는 게시 포트를 만들지 않아 Nginx 내부 HTTP200이어도 호스트 준비 조건은 실패했다. 도구는 0개 실행을 통과로 처리하지 않고 exit1·실패 요약을 남긴 뒤 자기 자원을 정리했다. 전용 bridge 네트워크로 변경 후 실제 14개가 통과했다. 전용 네트워크는 자원 분리이며 외부 통신 차단 보장이 아니다.
- Node 감시기 테스트는 skip/failure/timeout/interruption/expected failure/누락·개수 감소를 거부한다. Python 감시기는 누락/빈/skip/error/failure XML을 거부한다. 테스트 파일 존재·Maven 성공만으로 실제 통합 검사 실행을 추정하지 않는다.
- 직전 FE CI의 실패 3건을 확인했다. 복구 Flow 예시 2곳은 verificationId/등록 상태가 빠진 이전 계약이었고, 로그아웃 재시도는 204 응답 전에 판정했다. 소비자 fixture를 새 계약으로 바꾸고 실제 응답을 기다리도록 수정했다. 제품 타임아웃을 늘리거나 테스트를 생략하지 않았다.

## 남은 검증/설정 경계

GitHub의 공개 ruleset 조회에서는 main 대상 PR 정책만 보이고 status check 요구는 없었다. 별도 legacy branch protection 조회는 연결 도구 administration 권한 부족403, 브라우저 도구 초기화도 실패해 설정을 변경하지 못했다. **Settings → Rules → Rulesets에서 develop/main 대상 Require status checks to pass에 check를 필수로 설정해야 병합 차단까지 보장된다.** 기존 리뷰/병합 정책을 낮추지 않는다.

실제 NVDA·VoiceOver·TalkBack·OS 생체/PIN/패턴, 운영 HTTPS/Secure 쿠키·부하·실거래는 이번 자동 검사 범위가 아니다. 가상 WebAuthn을 실제 기기 인증 검수로 표현하지 않는다. 새 CI가 실행됐다는 사실과 최종 성공은 Actions 결과로 구분한다.
