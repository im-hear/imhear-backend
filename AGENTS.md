# imhear-backend 개발 지침

이 저장소는 Spring 금융 조회·인증·모의거래·알림을 담당한다.
지침은 구현 기준이며 기능의 구현 완료를 뜻하지 않는다. 현재 상태는 해당 브랜치 코드와 README에서 확인한다.

## 작업 순서

1. [README](README.md), git status, 작업 이슈를 확인한다. 기존 변경과 보류 브랜치를 보존한다.
2. [공통 규칙](docs/engineering/team-rules.md)을 읽는다. 개발·리팩터링·계약 변경은
   [이 저장소의 개발 기준](docs/engineering/development.md)에서 해당 도메인 항목을 읽는다.
   기능 구현·수정·리팩터링·PR 리뷰는 [도메인별 계층·영속성 기준](docs/engineering/architecture.md)과
   [예외처리 기준](docs/engineering/error-handling.md)을 함께 적용한다.
   인증·권한·개인 데이터·외부 입력·의존성·배포를 바꾸거나 보안 검토를 할 때는 [보안 정책](SECURITY.md)을 읽는다.
3. 이슈를 먼저 만들고 원격 develop 기반 작업 브랜치를 만든다. 리뷰만 요청받았으면 체크아웃·파일을 수정하지 않는다.
4. 변경할 계약·상태·실패 조건과 확인할 결과를 정한다. 미정 금융 정책은 가정으로 구현하지 않는다.
5. 작은 단위로 구현하고 변경 동작·실패 경로를 검증한다. 기능 구현·수정·리팩터링 및 PR은
   [성능 검사 기준](docs/engineering/performance.md)에 따라 영향 평가·측정·전후 비교를 수행한다. 실제 명령은 README와 CI를 확인한다.
6. 기존 PR 템플릿으로 결과와 미검증 범위를 남긴다. 기능 PR은 develop 대상 Squash,
   develop → main 릴리스는 Merge commit을 사용한다. 팀원 Approve 후 병합한다.

## 코드 배치와 리팩터링

- 신규 기능·클래스 추가·패키지 이동·구조 리뷰를 시작할 때 [구조 기준](docs/engineering/architecture.md)을 먼저 읽고 변경 클래스의 경로·역할·의존 방향을 정한다. `architecture.md`를 구조의 단일 기준으로 사용한다.
- 새 도메인은 domain/{기능명}, 공통 설정·오류·실제 공통 객체는 global/config·error·common에 둔다. 도메인 안에는 controller/service/repository/domain/dto/exception/config 중 필요한 역할만 만든다.
- 기존 코드 전환은 구조 기준의 단계적 적용 절차를 따른다. 요청된 담당 범위를 확인하고 패키지 이동과 동작 변경을 나누어 기존 API·오류·이벤트·SSE 계약을 검증한다.
- 완료 보고/PR에 적용한 계층·의존 방향과 회귀/성능 결과를 남긴다. 도구가 자동 강제하는 범위와 아직 수동 검토하는 기준을 구분한다.

시세 코드는 `domain/market`에 둔다. [시세 검증 절차](docs/market-api.md#시세-코드와-검증)에 따라 `MarketLayerArchitectureTests`와 기존 조회·SSE 오류 계약을 확인한다.

뉴스·공시 코드를 변경할 때는 [문서 도메인 계층](docs/engineering/documents-domain-layers.md)의 Controller → Service → Repository 경계를 유지하고 DocumentLayerArchitectureTests를 실행한다.

## HTTP·DB 오류를 변경할 때

[오류 처리 품질 계약](CONSTRAINTS.md)을 먼저 읽는다. 업무 계층은 HTTP 없는 BusinessErrorCode/BusinessException을 사용하고 API 계층은 ApiProblemCatalog Bean을 등록해 중앙 처리기에 연결한다. 기본 경로에 도메인별 Advice를 반복 생성하지 않는다. 입력 검증은 실제 Jakarta provider로 확인하고, 안전한 fieldErrors·반환값 검증 500·DB 분류 회귀 검사를 추가한다. 상세 연결 방식은 [공통 예외처리 사용법](docs/engineering/backend-exceptions.md)을 따른다. JDK 21의 Maven verify가 구조 검사까지 통과한 결과를 PR에 남긴다.

## 회원 인증 변경

[패스키 가입·로그인·복구](docs/passkey-auth.md)와 [JWT·Refresh 관리](docs/member-auth.md)를 계약으로 따른다. 이메일 확인 + 8~128자 비밀번호로 기본 가입을 완료하고 패스키는 선택 등록한다. 계좌·주문은 서버의 패스키 등록·행위 결합 재인증 경계를 유지한다. Access JWT + 회전형 Refresh 쿠키와 Redis 폐기 상태를 사용하며 Servlet 세션 인증을 재도입하지 않는다. 서명 알고리즘·kid/issuer/audience/type·TTL·회전 재사용·로그아웃 즉시 폐기를 확인한다. 토큰/키를 로그·URL·클라이언트 영구 저장소·Git·Docker 컨텍스트에 넣지 않는다. 로컬 키는 명시적 도구에서만 생성하고 운영 키는 secret 파일로 주입한다. 계약 변경 시 OpenAPI·실제 HTTP/Redis 검사·기존 예외처리 회귀를 함께 갱신한다.

## 반드시 지킬 경계

- 승인·체결·잔고·원장의 최종 책임은 Spring이다. 사용자 소유권·초안 상태·시세 유효성·가용 잔고를 쓰기 시점에 검증한다.
- 반복·동시 승인에서 중복 주문·체결을 막는다. 로컬 상태·멱등 결과·Outbox는 같은 MySQL 트랜잭션으로 확정하며, 증권사 호출은 별도 상태 확인·재조정으로 연결한다.
- 금융 조회는 제공자 기준 시각과 데이터 상태를 유지한다. Redis를 잔고·체결의 유일한 근거로 사용하지 않는다.
- 금액·시각·계약·로그의 공통 기준은 팀 규칙을 따른다. 비밀값은 추적하지 않는 로컬 .env 또는
  실행 환경의 안전한 secret 주입으로 관리하고 문서·로그·테스트·브라우저 번들에 복사하지 않는다.
- 관련 Skill이 있으면 해당 작업에 필요한 것만 읽고 적용한다. Skill이 없는 환경에서는 이 문서와 공식 문서로 진행한다.
- 공통 규칙 변경은 다른 세 저장소의 같은 문서에도 반영하고 관련 이슈·PR을 연결한다.

## Code Review Rules

리뷰할 때 [리뷰 운영](docs/engineering/code-review.md)과 변경 도메인의 개발 기준을 읽는다.
보안 경계와 결함 판단은 [SECURITY.md](SECURITY.md)를 함께 따른다.

- 성능 영향과 측정 증거를 [성능 검사 기준](docs/engineering/performance.md)으로 확인한다. 회귀·예산 위반과 미측정 범위를 구분하고 PR에 결과 또는 해당 없음의 근거가 있는지 검토한다.

- 신규 코드의 global/domain 배치와 계층 책임·호출 방향을 구조 기준으로 검토한다. 구조 전환 요청이 없는 기존 도메인 전체를 함께 이동하도록 요구하지 않는다.
- 사용자/서비스 권한 우회, 다른 사용자의 자원 접근, 승인 없는 체결 경로를 먼저 확인한다.
- 동시 승인·재시도·부분 실패에서 중복 체결, 초과 차감/매도, 원장·잔고·Outbox 불일치를 만드는 경로를 찾는다.
- 시세 시각 조작, 금액 정밀도 손실, 캐시 누락·지연 상태를 정상 현재가로 바꾸는 응답을 지적한다.
- 변경 코드의 호출자·소비자·테스트까지 확인하고, 발생 조건과 영향이 있는 결함을 근거 줄과 함께 한국어로 설명한다.
- 서식·이름 취향·미구현 후속 기능을 주된 지적으로 쓰지 않는다. 실행하지 않은 검증을 통과했다고 쓰지 않는다.
- 자동 리뷰 결과는 테스트·브랜치 보호·상대 팀원 리뷰를 대체하지 않는다.


## 인증 확인 대상과 비동기 소유권

최종 가입·비밀번호 재설정은 화면에서 확인한 verificationId와 서버의 HttpOnly 확인 상태가 일치해야 한다. 다른 탭의 쿠키/다른 이메일로 자동 전용하거나 ID 없는 요청을 허용하지 않는다. 변경 시 공유 쿠키를 사용하는 두 탭·두 계정으로 실제 통합 검사를 수행한다. [인증 계약](docs/passkey-auth.md)을 따른다.

## 결함 재발 방지와 완료 판정

[검증·회귀·CI 기준](docs/engineering/quality-gates.md)을 구현 전과 완료 전에 적용한다. 보호 조건과 실패 순서를 먼저 정하고, 반복 결함은 실제 경계의 회귀 테스트와 CI 실행으로 연결한다. 구현자 가정을 그대로 복제한 mock만으로 다중 탭·동시성·DB·배포를 검증했다고 쓰지 않는다. 수정한 소비자 fixture와 호출자·Docker 프록시도 확인한다.

최종 `check`는 [검증 기준](docs/engineering/quality-gates.md)의 변경 범위별 필수 검사와 실제 결과를 대조한다. skip/only/재시도/continue-on-error로 필수 인증 검사를 통과시키지 않는다. PR에는 검사 환경·명령·대상 버전·개수·미검증 범위를 남기고 전체 검증/보안 무결성을 근거 없이 주장하지 않는다. 팀원 리뷰와 실제 기기 검수는 별도다.

금융 기능은 정합성·무결성·멱등성·신뢰성을 우선한다. 위 검증 기준의 금융 보장 표에 따라 DB 제약·트랜잭션·중복 처리·장애 복구의 실제 보장 범위와 실패 주입 검사를 정한다. 일회 인증·Outbox·Kafka 도입 사실을 종단 멱등성/무손실의 증거로 대신하지 않는다. 미구현 기능과 측정하지 않은 수치는 포트폴리오 실적으로 적지 않는다.

## 변경 위험에 맞춘 빠른 CI

일반 코드 PR은 `fast`의 서식·단위/HTTP·구조 검사와 JAR 패키징을 실행한다. 인증·권한·공통/배포 설정·의존성 변경과 판정 불가 변경은 `full`로 실제 DB·Docker 인증·다중 탭 검사를 요구한다. 문서 전용 PR은 제품 빌드를 생략하고 main/develop 통합·수동 실행은 full이다. 세부 경로와 계획된 생략은 위 검증 기준과 `.github/ci_scope.py`를 따른다.

로컬에서 변경 기능의 실패·경합·DB 제약을 확인하고 실행 범위를 PR에 적는다. fast CI를 전체 통합 검증으로 표현하지 않는다. full에서는 quality의 검증 JAR로 현재 이미지의 ci-runtime target을 조립해 중복 Java 빌드를 피한다. 빌드 재사용은 같은 실행/커밋의 산출물에 한정한다. 일반 PR 2분 안팎은 측정할 목표이며 보장 수치가 아니다.
