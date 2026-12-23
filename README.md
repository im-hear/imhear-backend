# imhear-backend

## 키움 모의계좌 조회

회원 로그인과 패스키 등록을 마친 뒤 [회원별 모의계좌 연결 및 조회](docs/kiwoom-accounts.md)에 따라
서버 전용 연결 파일을 지정합니다. 기본값은 비활성입니다. 계좌 목록·예수금·자산평가금액·보유 종목 조회와 [주문 한도 확인·초안 생성](docs/order-drafts.md)을 지원합니다. 기본적으로 주문 전송은 꺼져 있습니다. [패스키 기반 키움 모의주문](docs/paper-orders.md)은 별도 설정 후 사용할 수 있습니다.

Java 21 LTS·Spring Boot 4.0.10·Maven Wrapper 기반 백엔드입니다.
파이프라인의 현재가·분봉·[일봉·주봉·월봉](docs/period-charts.md)과 PostgreSQL 종목 뉴스·공시 조회 API, Swagger UI와 Actuator health를 제공합니다.
기본 실행은 저장소 연결을 끈 상태이며 시세 API가 503을 반환합니다. [시세 API·실행 계약](docs/market-api.md)을 확인하세요.

## 준비

- Eclipse Temurin JDK 21 LTS
- Docker Desktop (컨테이너 실행 시에만 필요)

Maven은 별도 설치하지 않고 Wrapper로 실행합니다. `.java-version`, Maven, CI, Docker 모두 Java 21을 사용합니다.
Maven Enforcer는 다른 Java 버전으로 빌드하면 명확한 오류를 반환합니다.

현재 PC의 PowerShell에서는 세션에 다음 경로를 지정합니다. 다른 PC에서는 설치된 JDK 21 경로로 바꿉니다.
기존 JDK는 삭제하지 않으며, 시스템 전역 Java 설정도 변경하지 않습니다.

```powershell
$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-21.0.13.10002-hotspot'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
.\mvnw.cmd --version
```

## 설치·검증·실행

Windows PowerShell:

```powershell
.\mvnw.cmd -B -ntp verify
.\mvnw.cmd spring-boot:run
```

macOS / Linux:

```sh
chmod +x mvnw
./mvnw -B -ntp verify
./mvnw spring-boot:run
```

- 기본 포트: 8080
- 기동 확인: http://127.0.0.1:8080/actuator/health
- Swagger: http://127.0.0.1:8080/swagger-ui/index.html
- OpenAPI JSON: http://127.0.0.1:8080/v3/api-docs
- `verify`는 Java·POM 포맷 검사, API·Swagger·컨텍스트 테스트와 실행 JAR 패키징을 수행합니다.
- 기본 프로필: `local`. 실제 자격 증명 없이 실행합니다.
- `.env.example`은 템플릿입니다. Spring Boot는 `.env`를 자동으로 읽지 않으므로 로컬 실행 시 셸 환경 변수로 설정합니다.

Swagger의 `Try it out` → `Execute`로 요청할 수 있습니다. 기본 실행은 DB 없이 문서를 확인하는 용도라
정상 형식의 시세 요청도 `503 MARKET_UNAVAILABLE`을 반환합니다. 데이터가 있는 조회는
[로컬 파이프라인 연결 절차](docs/market-api.md#로컬-통합-검증)를 따릅니다.
키움 DATA 연결과 DB 복구 스냅샷은 [키움 조회 계약](docs/market-api.md#키움-조회와-db-복구-스냅샷-16)을 확인합니다.
실제 KIS 조회 결과를 보려면 [REST 데이터 연결 절차](docs/market-api.md#실제-kis-rest-데이터로-로컬-실행)를 따릅니다.
문서는 `local` 프로필에서 기본 활성화하며, 다른 프로필에서는 `API_DOCS_ENABLED=true`일 때만 활성화합니다.

## 회원 인증

이메일 확인과 비밀번호로 가입한 뒤 패스키를 선택 등록한다.
로그인 화면에서는 패스키를 먼저 안내하고, 등록하지 않았거나 기기를 사용할 수 없으면 이메일과 비밀번호로 로그인한다.
비밀번호 재설정과 패스키 분실 복구를 구분하고 계좌·주문 경로는 추가 보호한다. [API·보안·로컬 실행](docs/passkey-auth.md)을 따른다.
프런트 접속은 RP ID가 일치하는 http://localhost:5173을 사용한다.
Swagger만으로 OS 패스키 생성/인증을 대신할 수는 없다.

## 뉴스·공시 조회

`GET /api/v1/news?symbol=005930`, `GET /api/v1/disclosures?symbol=005930`을 제공합니다.
SELECT 전용 PostgreSQL 연결, 커서 페이지, 검색 설명·공시 날짜 정밀도와 오류 계약은
[뉴스·공시 API·로컬 실행](docs/documents-api.md)을 확인하세요. 기본 실행에서는 이 API도 503을 반환합니다.

## 코드 포맷과 주석

IntelliJ IDEA 2024.3에서 프로젝트 SDK·Maven Importer·Runner는 JDK 21로 설정합니다.
Maven 재가져오기 로그에 `ArtifactHandlerManager` / `Unable to create injector`가 나오면
Settings → Build Tools → Maven → Maven home path를 `Bundled (Maven 3)`로 바꾸고
`Reload All Maven Projects`를 실행합니다. 이 PC에서는 내장 Maven 3.9.9로 동기화한 뒤
IntelliJ 빌드 성공을 확인했습니다. CLI·CI의 Maven Wrapper 설정은 그대로 사용합니다.

Java는 4칸 들여쓰기와 Palantir 포맷을 사용합니다. 저장소 루트에서 자동 정리합니다.

```powershell
.\mvnw.cmd spotless:apply
.\mvnw.cmd -B -ntp verify
```

주석은 캐시 폴백, 원천 시각 보존, 결측 분봉 처리처럼 구현 이유를 짧게 설명합니다.
메서드 내용을 그대로 반복하는 주석은 추가하지 않습니다.

## Docker

```powershell
docker compose up --build -d
docker compose down
```

Compose는 로컬 `.env`의 선택적 포트/프로필 설정을 읽습니다.
CI는 Java 21 Maven 검증과 이미지 빌드를 수행합니다. MySQL·Redis 시세 조회 연결은 선택적으로 켤 수 있으며,
운영 배포는 별도 작업입니다. Kafka 현재가 소비는 기본 비활성인 선택 기능이며
[Consumer 실행·격리·복구 계약](docs/quote-event-consumer.md)을 따릅니다.
종목별 SSE는 [SSE 계약·FE 예시·단일 gateway 실행](docs/quote-sse.md)을 확인하세요.

## 협업

[Discord·Mattermost 개발 알림](docs/notifications.md)에서 알림 범위·Secrets 등록·활성화 순서를 확인합니다.

- [에이전트 작업 지침](AGENTS.md)
- [공통 개발 규칙](docs/engineering/team-rules.md)
- [저장소별 개발 기준](docs/engineering/development.md)
- [도메인별 계층·영속성 구조](docs/engineering/architecture.md)
- [공통 업무 예외·입력 검증 사용법](docs/engineering/backend-exceptions.md)
- [Codex·팀 코드 리뷰](docs/engineering/code-review.md)
- [보안 검토 정책](SECURITY.md)

[개발 지침](AGENTS.md)을 따릅니다. 초기 설정은 [#1](https://github.com/im-hear/imhear-backend/issues/1)에서 관리합니다.

## 초기 설정 검증 기록

2026-12-01 로컬 검증: Java 21 Maven verify, 컨텍스트 테스트 1개, JAR 패키징, Docker 이미지 빌드와 /actuator/health UP 통과.
GitHub Actions는 설정만 추가했으며 원격 실행 결과는 아직 없습니다.

## CI의 Maven 다운로드 오류

Maven Wrapper 설치 파일을 받지 못하면 컴파일·테스트가 시작되지 않습니다.
CI와 Docker는 설치 단계만 최대3회 확인하고, 실제 verify는 한 번 실행합니다.
[원인 확인·재시도 정책·검증](docs/troubleshooting/maven-wrapper-download.md)을 참고하세요.

## 이메일 회원 인증

이메일 가입·인증·로그인·Access JWT/Refresh 쿠키 기반 회원 API는 [회원 인증 계약](docs/member-auth.md)을 확인하세요. 전용 로컬 인프라는 tools/member-local.ps1 Start, 실제 인프라 테스트는 Test, 서버는 Run으로 실행합니다. JDK 21이 필요합니다.

## 결함 재발 방지 CI

[검증 기준과 실행 표](docs/engineering/quality-gates.md)를 따른다. 일반 PR은 서식·단위/HTTP·구조 검사와 JAR 패키징만 실행한다. 인증·권한·공통 설정·배포·의존성 변경은 실제 저장소 통합과 Docker 인증·다중 탭 검사를 추가한다. 문서 전용 PR은 제품 빌드를 생략한다. main/develop push와 수동 실행은 전체 검사다. 판정할 수 없는 변경은 전체 검사를 실행한다.

full 검사는 quality에서 생성한 JAR을 같은 workflow의 아티팩트로 받아 `docker build --target ci-runtime`으로 재사용한다. 기본 `docker build .`는 기존 Maven verify를 포함한다. CI용 JAR 하나만 Docker 컨텍스트에 허용하고 다른 target 출력과 비밀 파일은 제외한다. 최종 `check`는 계획한 검사와 실제 결과가 일치해야 통과한다. 일반 PR 2분 안팎은 최적화 목표이며 측정 결과와 구분한다.

로컬에서 변경 기능의 정상·실패 흐름을 검사하는 책임은 유지한다. 실제 보조기술·기기 인증·운영 부하와 GitHub 필수 체크 설정은 자동 검사 범위와 구분한다.

## 백엔드 이미지 게시

`main` push에서 전체 CI의 `check`가 성공하면 `publish`가 같은 실행의 검증된 JAR로
`ci-runtime` 이미지를 만들어 `ghcr.io/im-hear/imhear-backend:<전체 커밋 SHA>`로 게시한다.
게시 시점에 해당 커밋이 `main`의 최신 커밋이면 `latest`도 갱신한다.
Release PR 병합과 직접 push 모두 대상이다. PR 검사, `develop` push, 수동 실행에서는 게시하지 않는다.

게시 작업에서만 `GITHUB_TOKEN`에 `packages: write`를 부여한다.
릴리스 후 Actions에서 `publish` 성공을 확인하고 GitHub Packages에서 SHA와 `latest`가
같은 이미지 digest를 가리키는지 확인한다. EC2에서의 이미지 다운로드와 서버 재시작은 별도 단계다.

## EC2 백엔드 자동 배포

`main` push의 전체 검증과 이미지 게시가 성공하면 `ci.yml`이 같은 커밋의
[`cd.yml`](.github/workflows/cd.yml)을 호출한다. 기본값은 비활성이다.
[초기 설정과 복구 절차](deploy/README.md)를 완료한 뒤 저장소 변수
`BACKEND_CD_ENABLED=true`로 활성화한다. PR, develop, 수동 CI 실행은 배포하지 않는다.

## 시장 분석 중계 (#66)

회원 인증과 CSRF 토큰이 필요한 POST /api/v1/agent/market/analysis. 요청 예시는 다음과 같다.

```json
{"symbol":"005930","query":"최근 한 달 동안 주가 흐름은 어때?"}
```

- AGENT_BASE_URL은 내부 Agent 서버 주소(기본 http://127.0.0.1:8000), AGENT_INTERNAL_TOKEN은 Agent와 같은 서버 전용 토큰이다. 토큰이 없으면 요청 시 503이다. 브라우저에 전달하지 않는다.
- 종목은 005930, 000660, 035420, 005380, 035720, 373220 또는 시장 분석 전용 086280(현대글로비스)이다. 질문은 1~500자다.
- HTTP 200은 symbol, status, answer, horizon, sourceRef, asOf를 반환한다. SUCCESS와 PARTIAL은 차트 근거를 포함하며 INSUFFICIENT_EVIDENCE와 CLARIFY는 근거가 없다.
- 입력 오류 400, 인증 및 CSRF 오류 401/403, 잘못된 응답 502, 사용 불가 503 (`MARKET_AGENT_UNAVAILABLE`), 시간 초과 504. 자동 재시도 없음.
- 단일 인스턴스당 분석 동시 요청을 4개로 제한한다. Agent가 동일 Spring의 공개 현재가·차트 API를 다시 호출하므로 요청 처리 여유가 필요하다. 연결 3초, 요청 28초다.
