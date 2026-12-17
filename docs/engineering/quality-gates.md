# 결함 재발 방지와 검증 기준

## 구현 전에 정할 것

요구사항에서 **관찰 가능한 결과와 깨지면 안 되는 조건**을 먼저 적는다. 구현 함수 이름을 기대값으로 복사하지 않는다. 변경한 경계의 제공자·소비자·상태 소유자·배포 경로를 확인하고, 해당 조건을 가장 직접 검증하는 계층을 선택한다.

| 경계 | 먼저 질문할 실패 조건 | 확인할 결과 |
| --- | --- | --- |
| 비동기 상태 | A 요청 → 로그아웃/B 로그인 → A 성공·실패 도착 | A가 B의 정보·오류·토큰을 덮거나 지우지 않음 |
| 공유 브라우저 상태 | 두 탭에서 서로 다른 대상 확인, CSRF 쿠키 변경 | 화면에서 확인한 대상만 최종 처리, 다른 증명은 소모하지 않음 |
| 권한·상태 변경 | 미인증·다른 소유자·재사용·만료·중복 제출 | 고정된 오류 계약, 무권한 변경·부분 성공 없음 |
| 의존성 | 연결 불가·잘못된 응답·알 수 없는 DB 오류 | 일시 장애와 내부 오류 구분, 빈 성공/재시도 가능으로 위장 안 함 |
| 배포 | Vite/직접 API는 정상, 배포 프록시·캐시는 다른 설정 | 실제 빌드 이미지의 경로·쿠키·no-store·401/403 유지 |
| 접근성 | 오류·취소·확대·키보드·음성 모드 | 조작 가능, 오류와 복구 행동 전달, 비밀 낭독 없음 |

모든 기능에 표 전체를 기계적으로 복제하지 않는다. 바뀐 경계와 관련된 조건을 선정하고 제외 이유를 남긴다. 인증·권한·개인정보·금융 쓰기는 정상 흐름만 확인하고 완료하지 않는다.

## 버그를 고칠 때

1. 발생 순서·환경·기대 결과·실제 결과를 적고, 가능한 경우 수정 전 실패를 재현한다.
2. 원인을 지키는 최소 회귀 테스트를 추가한다. sleep 시간 증가, 재실행, mock으로 실제 경계 대체, skip/only로 통과시키지 않는다. 지연 응답은 제어한 Promise/응답으로 순서를 만든다.
3. 수정 후 같은 실패 조건과 정상 흐름을 확인한다. 실제로 재현하지 못했다면 그 한계를 명시하고 재현했다고 쓰지 않는다.
4. 반복 결함은 아래 실행 표에 연결하고 CI에서 실행한다. 지침 문장이나 테스트 파일 존재만으로 강제됐다고 주장하지 않는다.
5. 별도 검토 단계에서는 diff뿐 아니라 호출자·소비자·배포 설정·테스트의 잘못된 가정을 다시 확인한다. 구현자의 자체 검토·Codex 자동 리뷰·팀원 승인은 구분한다.

## 완료 증거

PR에는 대상 커밋/서로 맞춘 버전, 실제 실행 명령·환경·통과/실패/skip 개수, 배포 이미지 검사 여부, 미검증 범위를 적는다. 부분 검사·예전 커밋의 성공을 '전체 흐름 검증 완료'로 확대하지 않는다. 미실행·실행 실패·확인된 결함을 구분한다. UI 기기 에뮬레이션/axe는 실제 VoiceOver·TalkBack·OS 기기 인증 검수를 대신하지 않는다.

## CI의 강제 범위

PR마다 `scope`가 분류기 자체 검사 후 실제 병합 트리와 기준 커밋을 비교한다. 문서만 바뀌면 `docs`, 명시한 일반 시장/뉴스·공시 코드·테스트는 `fast`다. 인증·권한·공통 설정·배포·의존성과 미분류 경로가 포함되거나 비교가 불확실하면 `full`이다. 일반 경로는 domain/documents·domain/market·기존 market 아래 Java와 해당 테스트 및 분류기에 명시한 조회 API 테스트다. security/permission/authentication/authorization/credential 이름이 포함된 경로는 이 안에서도 full이다. 경로의 정확한 단일 기준은 `.github/ci_scope.py`다. 이름 이동은 이전/새 경로를 모두 판단한다.

| 범위 | quality | 실제 통합 검사 |
| --- | --- | --- |
| docs PR | 분류기 검사와 최종 판정, 제품 빌드 없음 | 생략 |
| fast PR | JDK21·Wrapper·Spotless·단위/HTTP mock/구조 테스트·JAR 패키징 | DB·Redis·Mailpit과 브라우저 통합 생략 |
| full PR | fast 검사 + 격리 PostgreSQL·MySQL·Redis·Mailpit 실제 통합 및 필수 인증 실행 감시 | 실제 Docker 인증·두 이메일 다중 탭 필수 |
| main/develop push·수동 실행 | full | 전체 검사 |

조회 도메인 안이어도 `/config/`와 Configuration/Config/Settings/DataSources/Connections Java 파일은 런타임·DB 연결 설정이므로 full이다.

일반 PR은 2분 안팎을 목표로 하며 실제 시간은 Actions에서 측정한다. 목표를 달성했다고 가정하지 않는다. 로컬에서 변경한 사용 사례·실패 순서·필요한 실제 DB/동시성 검사를 수행할 책임은 유지한다. fast 성공은 실제 저장소 정합성이나 전체 인증 검증 성공을 뜻하지 않는다.

최종 **`check`**는 `.github/ci_scope.py --check`에서 분류 결과와 실제 작업 결과를 대조한다. 선택된 작업 실패·취소·누락과 예상 밖 생략은 실패한다. fast에서 생략하도록 계획한 통합 검사만 생략을 허용한다. 같은 PR의 구버전 실행은 취소하고, main/develop 통합 실행은 취소하지 않는다.

quality가 생성한 JAR은 full일 때 현재 workflow 실행의 `verified-backend-jar` 아티팩트로 전달한다. auth-regression은 그 JAR을 `ci-runtime` target에 복사하고 Java 컴파일·Maven 테스트를 반복하지 않는다. 이미지의 `org.opencontainers.image.revision` label로 현재 검사 커밋을 확인하며 다른 실행/커밋의 JAR을 대신 다운로드하지 않는다. 기본 Dockerfile의 마지막 production target은 독립 빌드 시 기존 Maven verify를 유지하고 두 target은 같은 JRE·UID·ENTRYPOINT를 사용한다. peer 이미지는 검사 도구에서 한 번만 빌드한다.

상대 저장소는 `.github/auth-peer-revision`의 검토한 40자리 SHA를 checkout한다. PR 코드와 해당 peer의 조합이 검증 대상이다. 새 계약은 양쪽 PR과 배포 순서를 적고 pin을 함께 갱신한다. 임의로 최신 develop을 받아 통과 조합이 바뀌게 하지 않는다. 현재는 BE #35와 FE #43의 동시 배포가 필요하며, pin은 병합/배포 완료의 증거가 아니다.

`tools/run-auth-ci.mjs`는 frontend가 소유한다. 현재 저장소의 검증 산출물 이미지와 한 번 빌드한 peer 이미지를 사용하고 전용 Docker 네트워크의 MySQL·Redis·Mailpit·Spring과 Nginx를 사용한다. 매 실행마다 새 비밀번호·RSA 키를 만들고 DB/키 볼륨·컨테이너를 정리한다. 기존 로컬 서버·DB를 종료/삭제하지 않고 포트 충돌 시 실패한다. 일반 로컬 SMTP/.env/실계좌/유료 API를 사용하지 않는다. 두 검사 묶음은 새 인증 제한 namespace로 분리하며 운영 제한을 완화하지 않는다.

인증 Playwright는 only·재시도·실패 trace를 허용하지 않고, 등록 테스트 수 및 실제 성공 수를 대조해 skip/expected failure/누락을 거부한다. 아티팩트에는 SHA·개수·시간·상태만 담은 `var/auth-ci/summary.json`만 올린다. 메일·복구 코드·쿠키·개인키·네트워크 trace·DOM 스냅샷을 업로드하지 않는다.

워크플로 실패와 GitHub의 병합 차단 설정은 별개다. develop/main의 브랜치 보호 또는 ruleset에 **check**를 필수로 유지해야 한다. 연결 도구의 administration 권한 부족(403)으로 이번 작업에서는 보호 설정을 조회/수정하지 못했다. CI 통과를 보안 무결성이나 모든 예외 처리의 보장으로 표현하지 않는다.

## 반복 결함 → 실행 검사

| 결함 | 실행 검사 | CI 경로 |
| --- | --- | --- |
| 다른 이메일 확인 쿠키가 가입·재설정 대상을 바꿈 | `PasskeyIntegrationTests`의 signup/reset 다중 대상 409와 증명 보존 | full quality의 실제 MySQL/Redis/Mailpit Maven verify |
| 만료/소모된 확인 권한, 중복 이메일·알 수 없는 계정 처리 | `PasskeyIntegrationTests`의 기존 계정·TTL·일회성 HTTP 검사 | full quality |
| JWT·회전·로그아웃·재사용·TTL 회귀 | `MemberIntegrationTests`, `RefreshGrantStoreTests` | full quality |
| 통합 환경 변수가 빠져 모든 실저장소 검사가 skip | `tools/check_auth_results.py`가 Surefire XML의 최소 수와 각 testcase 검사 | full quality의 verify 직후 |
| 검사 누락 감시기가 skip/빈 결과를 허용 | `tools/test_check_auth_results.py` | quality |
| 서버 API 단독 정상이나 실제 브라우저/프록시 계약 실패 | peer FE의 Docker 인증·세션 개인정보 DOM 회귀 15개 이상·실제 다중 탭 2개 이상 | auth-regression |
| 알 수 없는 DB 오류 503 오분류·MVC 내부 오류 입력 오류화 | `DatabaseFailuresTests`, `GlobalExceptionHandlerTests` 등 global/error의 기존 회귀 | quality의 Maven verify |

통합 결과 감시 최소 수는 PasskeyIntegration 17, MemberIntegration 18, RefreshGrantStore 8이다. 의도적으로 테스트를 통합/삭제하면 보호 조건을 잃지 않는 근거와 함께 이 기준을 리뷰한다.

## 로컬 실행

```sh
python3 -m unittest discover -s tools -p test_check_auth_results.py -v
# MEMBER_INTEGRATION=true 및 격리 MySQL/Redis/Mailpit을 준비한 Maven verify 이후
python3 tools/check_auth_results.py
# 브라우저 검사는 peer FE의 npm ci / Playwright 설치 이후
node /path/to/imhear-frontend/tools/run-auth-ci.mjs /path/to/imhear-frontend .
```

Windows 기존 실저장소 검사는 `tools/member-local.ps1 -Action Test`를 사용한다. 일반 JAR 빌드에서 환경상 생략한 통합 검사를 CI 성공으로 간주하지 않는다.

## 금융 데이터의 정합성·무결성·멱등성·신뢰성

새 기능은 아래 보장 조건과 이를 깨뜨리는 실패 순서를 먼저 설계한다. 표의 기법은 적용 기준이며 모든 주문·원장 기능이 이미 구현됐다는 뜻이 아니다.

| 품질 | 보장할 조건 | 적용 기법 | 필요한 검증 |
| --- | --- | --- | --- |
| 정합성 | 사용자·계좌·종목·가격/asOf가 같은 대상을 뜻하고 관련 영구 상태가 함께 확정됨 | 소유권 재검사, BigDecimal/단위 계약, 같은 DB 트랜잭션, 상태 버전·조건부 갱신/잠금 | A→B 전환 중 지연 응답, 동시 쓰기, 실패 rollback, 원장-잔고 대사 |
| 무결성 | 잘못된 값·타인 권한·깨진 참조가 영구 상태로 들어가지 않음 | 경계 validation, DB unique/FK/CHECK, 서버 인가, 서명·용도·TTL·일회 권한 검증 | API 우회·직접 잘못된 저장, 제약 위반, 만료/재사용, 타 사용자 접근 |
| 멱등성 | 같은 업무 의도의 중복 전송/소비가 중복 효과를 만들지 않음 | 사용자+작업 범위 idempotency key, 요청 fingerprint, 영구 unique 및 실행 상태/기존 결과, Consumer 중복 처리 | 동시 첫 요청, 같은 키 같은/다른 본문, 응답 유실 후 재조회, 동일 이벤트 재전달 |
| 신뢰성 | 장애·중단·재연결 때 결과를 잃거나 성공으로 오해하지 않고 복구 가능 | timeout·제한된 backoff+jitter, 로컬 변경+Outbox 동시 커밋, 재처리/격리, 상태 조회·재조정·대사 | DB/Kafka/제공자 부분 장애, 커밋 후 프로세스 중단, 발행 중복, 지연·순서 역전 |

- 인증의 일회성 토큰/확인 ID는 **재사용 방지**다. 중복 요청에 기존 업무 결과를 돌려주는 주문 멱등성까지 구현했다고 표현하지 않는다.
- DB와 증권사 호출을 하나의 트랜잭션이라고 표현하지 않는다. 외부 주문 timeout은 결과 미확인으로 남기고, 새 주문을 자동 발행하지 않는다. 실행 기록과 증권사 상태 조회·재조정으로 연결한다.
- Outbox는 DB 변경과 발행 의도의 원자성을 다룬다. Kafka 발행 중복은 별도 Consumer 멱등 처리 대상이다. Redis TTL·버튼 비활성화·Kafka 설정만으로 종단 exactly-once를 주장하지 않는다.
- 프런트는 잔고·체결의 최종 근거가 아니다. 서버 확정 이전 성공 표시·자동 쓰기 재시도를 금지하고, 사용자/세대 전환 시 개인 상태를 폐기한다. 지연 시세는 기준 시각과 상태를 유지한다.
- CI는 현재 구현한 보장 조건에 맞는 실제 DB·동시성·사용자 흐름 검사를 실행한다. 아직 없는 주문·원장·Outbox 검사를 통과했다고 쓰지 않는다. 새 기능 PR은 필요한 제약·트랜잭션·중복/복구 검사를 함께 제출한다.

포트폴리오에는 **문제/실패 순서 → 선택한 기법과 보장 범위 → 자동 재현 테스트 → 실행 환경과 측정 결과 → 남은 한계**를 남긴다. 처리량·p95·중복 효과 수·대사 불일치 수·복구 시간은 실제로 측정한 것만 사용한다. 이번 인증 CI의 증거를 매매 시스템 전체의 무결성·멱등성 보장으로 확대하지 않는다.
