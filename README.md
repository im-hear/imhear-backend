# imhear-backend

Java 21 LTS·Spring Boot 4.0.10·Maven Wrapper 기반 초기 개발 환경입니다.
파이프라인의 현재가·분봉을 읽는 API와 Actuator health를 제공합니다.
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
- `verify`는 컨텍스트 기동 검사와 실행 JAR 패키징을 수행합니다.
- 기본 프로필: `local`. 실제 자격 증명 없이 실행합니다.
- `.env.example`은 템플릿입니다. Spring Boot는 `.env`를 자동으로 읽지 않으므로 로컬 실행 시 셸 환경 변수로 설정합니다.

## Docker

```powershell
docker compose up --build -d
docker compose down
```

Compose는 로컬 `.env`의 선택적 포트/프로필 설정을 읽습니다.
CI는 Java 21 Maven 검증과 이미지 빌드를 수행합니다. 운영 배포·DB·Redis·Kafka 연동은 후속 이슈입니다.

## 협업

[Discord·Mattermost 개발 알림](docs/notifications.md)에서 알림 범위·Secrets 등록·활성화 순서를 확인합니다.

- [에이전트 작업 지침](AGENTS.md)
- [공통 개발 규칙](docs/engineering/team-rules.md)
- [저장소별 개발 기준](docs/engineering/development.md)
- [Codex·팀 코드 리뷰](docs/engineering/code-review.md)
- [보안 검토 정책](SECURITY.md)

[개발 지침](AGENTS.md)을 따릅니다. 초기 설정은 [#1](https://github.com/im-hear/imhear-backend/issues/1)에서 관리합니다.

## 초기 설정 검증 기록

2026-12-01 로컬 검증: Java 21 Maven verify, 컨텍스트 테스트 1개, JAR 패키징, Docker 이미지 빌드와 /actuator/health UP 통과.
GitHub Actions는 설정만 추가했으며 원격 실행 결과는 아직 없습니다.
