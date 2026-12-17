# 인증 PR 리뷰 반영과 develop 통합 (2026-12-18)

대상: backend #35 / frontend #43. 요청된 develop 통합 및 Docker·세션 개인정보·다중 탭 확인 대상 리뷰를 반영했다.

## 수정과 근거

| 항목 | 수정 전 재현 | 수정 |
| --- | --- | --- |
| develop 충돌 | .gitignore, README.md 충돌 | develop 3573561을 병합 커밋 8924c28로 반영. var/.superpowers 제외와 뉴스·공시/인증 설명 모두 유지 |
| Docker 인증 전달 | 동일 서버 CSRF는 200, 기존 Nginx 설정 컨테이너는 404 | auth/members 명시적 경로 프록시, 모든 응답 no-store, 요청/응답 proxy buffering 및 proxy cache 해제 |
| 개인정보 세대 경계 | 회귀 10개 중 7개 실패: refresh 뒤 지연 응답/새 로그인/확정 만료/로그아웃 초기화 | 최초·갱신 뒤 조회 모두 세대 확인. 이전 성공/실패는 새 사용자에 적용하지 않음. 확정 401 시 회원·보안·Access 정리, 요청 즉시 로컬 로그아웃 |
| 다중 탭 최종 대상 | 쿠키만으로 최종 대상 결정 | 화면의 verificationId + HttpOnly 쿠키 + 용도를 서버가 검증, 불일치 409. 다른 탭 확인 권한은 소비하지 않음 |
| 다중 탭 CSRF | 다른 탭 로그인 후 이전 CSRF 값으로 정상 재설정도 403 | 명시적 쓰기마다 최신 CSRF GET, 진행 중인 GET만 합침. POST 자동 재전송 없음 |

로그아웃 서버 실패는 완료로 가장하지 않는다. 화면의 개인정보는 숨긴 상태에서 서버 로그아웃 재시도 버튼을 제공한다. 이후 전체 페이지를 다시 열어도 서버 쿠키가 폐기됐다고 보장하는 것은 아니므로 실패 안내를 무시하지 않는다.

## 계약과 저장

[인증 계약](../passkey-auth.md)의 verificationId는 사용자/기기 비밀키나 로그인 토큰이 아니다. 이메일 확인 후에만 반환하며, 클라이언트 메모리에만 보관한다. 가입/재설정 입력 DTO가 43자 형식을 검증하고 서버가 일회 확인 상태와 비교한다. 오래된 ID 없는 확인 상태는 새 메일 확인으로 전환한다. 두 PR의 계약을 함께 적용해야 하며 이전 열린 가입/복구 화면은 새로 시작한다. 추가 MySQL 마이그레이션은 없다.

세션은 현재 사용자 세대의 Promise만 갱신을 합치며, 키보드·패스키 응답까지 새 사용자 상태를 덮지 않도록 확인한다. 일반 로그인 성공을 패스키 로그인으로 표시하던 프로필 문구도 일반 로그인 안내로 맞췄다.

## 재현 가능한 Docker 검사

백엔드 별도 터미널:

```powershell
./tools/member-local.ps1 RunE2e
```

프런트 별도 터미널 (기존 5173 서버를 종료한 뒤):

```powershell
$env:BACKEND_UPSTREAM = 'host.docker.internal:8081'
docker compose -p imhear-auth-ui up --build -d
$env:AUTH_DOCKER_CONTAINER = docker compose -p imhear-auth-ui ps -q imhear-frontend
npm run test:auth:docker
# 다음 배치는 전용 Spring RunE2e를 재시작해 독립 제한 namespace에서 진행
npm run test:auth:binding
```

Docker 설정의 globalSetup은 지정 컨테이너의 8081 upstream, localhost:5173 포트, Nginx/no-store 응답을 확인한다. 일반 Vite/8080 SMTP 환경으로 자동 테스트가 우회하지 않게 한다. 자동 메일은 Mailpit이며 실제 Gmail로 발송하지 않았다.

처음 수동 Docker run은 default bridge에 띄워 embedded DNS가 없었다. Compose와 같은 사용자 정의 네트워크로 실행해 해결했다. Nginx의 Docker DNS 정책을 외부 DNS로 바꾸지 않았다. 최초 새로고침 검사는 로그인 복원 POST 완료 전 reload하여 응답을 취소했다. 실제 복원이 완료된 화면을 확인한 다음 reload하도록 테스트를 동기화했다. 이 실패들을 최종 성공으로 계산하지 않는다.

반복 검사에서 Redis 13의 imhear:passkeys:e2e:limits:* 카운터만 초기화했다. 회원·토큰·확인 권한 및 일반/운영 요청 제한은 초기화하지 않았다.

## 검증 결과

- develop 통합 직후: lint·format·타입/빌드, 단위 232 통과·기존 제외 2, 전체 UI 131 통과·시세 환경 제외 1, PWA 7 통과.
- 수정 전 세션 회귀: 7 실패/3 통과 → 수정 후 10 통과. 이후 CSRF 계약까지 포함한 전체 프런트 단위 242 통과·기존 제외 2.
- 최종 Spring verify: 총 325개 중 296개 통과·환경 제외 29, 실패/오류 0. 회원/패스키 실제 통합 17개 통과. 다중 탭 가입·재설정은 거절 후 두 계정 모두 변경되지 않으며 현재 탭의 올바른 확인 권한은 계속 사용할 수 있음을 확인.
- 세션 지연/확정 만료/로그아웃 실패 재시도·인증 안내·프로필/소셜 UI 회귀 21개 통과.
- Docker 이미지 빌드와 nginx -t 통과. 실제 Nginx → Spring → MySQL/Redis/Mailpit의 기본 인증·기기 복구·상태/헤더/CSRF 검사: 12개 통과 회차 확인.
- 최종 Docker 다중 탭 검사 2개 통과: 첫 탭 요청의 409 거절, 두 계정의 기존 비밀번호 보존, 다른 탭의 정상 제출 성공까지 실제 공유 쿠키로 검증했다. 최종 일반 Docker 인증 12개도 다시 통과했다.

로컬 로그는 추적하지 않는 BE var/pr35-binding-final-verify.log, FE var/pr43-merge-*.log, pr43-session-before/after.log, pr43-review-final-unit.log, pr43-review-e2e.log, pr43-docker-*.log (binding-final/release 회차 포함)다. 원문 메일·토큰·가상 개인키·브라우저 trace는 PR에 올리지 않는다.

## 성능과 한계

Docker 로그인은 CSRF GET+로그인 POST, 동시성 1·준비 2회·측정 6회에서 p50/p95 180/212ms, 오류 0, 로컬 p95 예산 1,500ms 이내였다. 최종 var/pr43-docker-auth-release.log의 수치다. 소수 로컬 표본이며 운영 SLO나 성능 향상을 주장하지 않는다. 일반 Spring 직접 호출의 동일 검사 p50/p95는 58/69ms이며 서로 다른 전송 환경을 개선율로 비교하지 않는다.

확인 ID 비교는 같은 Redis 상태의 비교/소비 조건을 사용하고 DB 조회를 추가하지 않는다. 세션 가드는 오래된 응답의 적용을 막으며 정상 회원 조회의 최대 호출 수(401 시 한 번 갱신 후 재조회)는 늘리지 않는다. 명시적 쓰기마다 CSRF GET을 수행하는 비용은 위 Docker 로그인 측정에 포함한다.

운영 부하·실기기 INP/LCP·VoiceOver/TalkBack/NVDA, 실제 기기 PIN/패턴·생체인증·Gmail 배달성은 별도다. 금융 주문 내용 결합 재인증 및 실제 주문/소셜 서버는 후속이며 성공으로 표시하지 않는다.
