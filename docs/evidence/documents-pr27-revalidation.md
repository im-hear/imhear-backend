# PR #27 develop 통합·재검증 — 2026-12-16

## 범위와 기준

- 기준 develop: a5de15849ea8a859f0646db3112c2103152d6a8e (공통 예외처리 PR #30).
- 통합 커밋: f9d1224. 동작 보완: 156630f.
- 본인 documents 코드만 domain/documents/{controller,service,repository,domain,dto,exception,config}로 정리했다.
- Swagger 설정은 global/config에 배치했다. 공통 global/error 구현은 최신 develop과 동일하다.
- 기존 Market/SSE 계약, DATA 테이블·인덱스·수집기·Outbox는 변경하지 않았다.

## 리뷰 반영

| 지적 | 적용·증거 |
| --- | --- |
| 모든 DataAccessException을 503으로 반환 | DatabaseFailures로 분류한다. 확인된 일시 장애만 DOCUMENTS_UNAVAILABLE 503, SQL 문법·컬럼·권한·미분류는 INTERNAL_ERROR 500. 실제 격리 PG에서 컬럼 이름 변경과 SELECT 권한 회수 후 HTTP 500/retryable=false/원천 비노출 확인, finally로 복원 |
| MVC 5xx가 INVALID_REQUEST | DocumentErrors는 공통 GlobalExceptionHandler를 확장하고 400 필드 오류만 확장한다. HttpMessageNotWritableException의 실제 MVC 처리 경로에서 INTERNAL_ERROR 500 확인 |
| URL host/port, hash, corpCode 소비자 불일치 | 실제 Repository RowMapper를 통과하는 42개 경계 fixture 추가. 잘못된 포트는 실제 PG→MockMvc에서도 DOCUMENT_DATA_INVALID 503/retryable=false 확인 |
| 최신 공통 업무 예외 연결 | DocumentFailure는 HTTP 없는 BusinessException/BusinessErrorCode, DocumentErrorCode는 ApiProblemCatalog Bean. 필드별 400 외 처리는 중앙으로 위임 |
| 성공 응답 캐시 정책 | 회사·뉴스·공시 성공 응답의 Cache-Control: no-store를 HTTP 테스트로 확인 |

카탈로그 등록 검사 추가 직후 미등록 상태로 실패했고, 등록·업무 예외 연결 후 대상 62건이 통과했다.
프런트엔드 보류 변경은 이번 작업에서 수정·커밋·푸시하지 않았다.

## 전체 검증

Windows / Eclipse Temurin Java 21.0.13.1 / Maven Wrapper / 로컬 Docker PostgreSQL.
실제 수집 DB가 아닌 이름이 _test로 끝나는 DB에서 테스트별 임의 스키마를 생성·정리했다.
Spring은 별도 SELECT 전용 역할을 사용했다. 본 테스트의 컬럼·권한 변경도 해당 격리 스키마에 한정한다.

| 명령·절차 | 결과 |
| --- | --- |
| DOCUMENTS_INTEGRATION=true + ./mvnw -B -ntp clean verify | 총 222건, 실행 205건 통과, 기존 환경 조건부 17건 제외, 실패·오류 0. Spotless/ArchUnit/실제 PG/Swagger/Market 회귀 포함. 2026-12-16 13:59 KST 완료 |
| sh tools/test-maven-bootstrap.sh | 최초 성공 / 일시 실패 후 성공 / 최대 횟수 소진 3개 통과. --version만 재시도 |
| Frontend PR #41 HEAD 82b10d43e5ba1ea9abc072cca6206a6b88f529e7의 공개 parseDocumentPage 호환성 | git show로 커밋된 코드·기본 fixture만 추출, TypeScript로 변환해 Node 26.13.1에서 23건 통과. 유효 프로필·잘못된 문자/범위의 포트·해시·기업코드 확인. 로컬 프런트 변경 제외 |
| 전체 경계 fixture | backend 42건 통과. frontend의 추가 42개 fixture 검사는 아직 별도 보류 변경이며 원격 CI 양쪽 통과로 표시하지 않음 |

DB를 사용하지 않는 Docker 이미지 내부 테스트는 별도 실행이며 실제 PG 검증을 대체하지 않는다.
GitHub Actions는 별도 PostgreSQL을 생성해 verify 후 Docker 빌드를 수행한다. 최종 원격 실행 결과는 PR의 최신 CI를 확인한다.

## 성능

기능 테스트 성공과 성능 목표 충족을 구분한다. 156630f 코드, 실제 격리 PG, 동시성 1의 서비스+JDBC 측정이다.
각 항목 워밍업 5회+20표본, 한 요청 SQL 1회, 오류 0/20. HTTP 부하·운영 처리량 측정은 아니다.

| 대상 | 데이터/limit | 최신 p95 | 목표·판정 |
| --- | --- | --- | --- |
| 뉴스 첫/다음 | 2만건/100종목, 20 | 10.998 / 10.027ms | 200ms 이내 |
| 공시 첫/다음 | 2만건/100종목, 20 | 2.227 / 2.014ms | 200ms 이내 |
| 회사 대표 크기 | 10만 법인 중 코드 있는 4천, 10 | 37.024ms | 200ms 이내 |
| 회사 고중복 스트레스 | 10만 코드 행/서로 다른 4천 코드, 10 | 230.656ms | 200ms 초과. 기존 알려진 한계 재현, 해결로 표시하지 않음 |

[최신 실행계획·원시 측정](documents-pr27-performance.txt)을 함께 보관했다.
develop에는 이 문서 조회 기능이 없어 develop 대비 API 지연 전후 비교는 불가능하다.
기존 12/14 측정값과는 실행 환경·시점이 달라 속도 개선을 주장하지 않는다.
고중복 규모로 증가하면 DATA 소유 인덱스·검색 모델의 별도 검토가 필요하다.

## 남은 범위

- 운영 동시 부하·고중복 회사 검색의 목표 초과.
- 프런트의 추가 경계 fixture 발행은 별도 작업. 백엔드 배포 후 소비 화면을 배포한다.
- 공시 원본 파일·본문 수집, AI 생성 요약, 알림·인증 추가는 이 조회 PR 범위가 아니다.
