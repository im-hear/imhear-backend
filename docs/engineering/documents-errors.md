# 뉴스·공시 조회 예외 사유

기준: Spring의 PostgreSQL 뉴스·공시·회사 검색 읽기 API. 발생 조건을 확인할 수 있는 실패만 분류한다.
DART/뉴스 제공자 직접 호출·수집기·본문 다운로드·AI 요약 생성은 별도 경계다.

## 공개 계약과 세부 사유

DocumentFailure.Reason enum은 내부 실패 사유 27종을 표현한다.
Reason.name()은 구체적인 사유, Reason.code()는 기존 공개 오류 분류다.
여러 사유가 같은 공개 code를 사용할 수 있으며, ApiProblemCatalog에는 공개 매핑 3종만 등록한다.
INTERNAL_ERROR는 기존 공통 매핑을 사용한다. Reason.values()를 API 카탈로그에 직접 등록하지 않는다.

| 공개 code | HTTP | retryable | 복구 방향 |
| --- | --- | --- | --- |
| INVALID_DOCUMENT_QUERY | 400 | false | 검색 조건/페이지 크기/커서를 수정 |
| DOCUMENTS_UNAVAILABLE | 503 | true | 기존 읽기 API의 복구 힌트 유지. 비활성 설정은 관리자가 활성화/설정을 확인 |
| DOCUMENT_DATA_INVALID | 503 | false | 원천 저장 자료를 점검·정상화한 뒤 재조회 |
| INTERNAL_ERROR | 500 | false | traceId로 서버·SQL·권한·스키마 문제 조사 |

HTTP status, code/detail/fieldErrors/retryable/traceId, 기존 한국어 안내를 보존한다.
내부 Reason 이름을 응답에 추가하지 않는다. 구체적인 Reason은 서버 예외 객체의 reason()으로 확인한다.
조회 실패 분류는 자동 재시도를 실행하지 않으며, 503을 근거로 무제한 재시도하지 않는다.
Reason에는 SQL·URL·검색어·접수번호 원문을 넣지 않는다. 실제 기술 원인은 cause로 보존한다.

## 검색·페이지 입력 (400)

| Reason | 발생 조건 | 검사 위치 |
| --- | --- | --- |
| INVALID_SYMBOL | 종목 코드 누락 또는 숫자/영문 대문자 6자리 형식 불일치 | DocumentQuery |
| COMPANY_QUERY_EMPTY | 회사 검색어 null/공백 또는 정규화 후 빈 문자열 | CompanyQuery |
| COMPANY_QUERY_TOO_LONG | 원문 또는 NFKC 정규화 결과 100자 초과 | CompanyQuery |
| COMPANY_QUERY_INVALID_CHARACTERS | 정규화된 검색어에 제어 문자 포함 | CompanyQuery |
| PAGE_SIZE_OUT_OF_RANGE | limit이 1~100 범위 밖 | CompanyQuery/DocumentQuery |
| CURSOR_MALFORMED | 길이·Base64URL·버전·필드 수·날짜·문서 ID 형식 오류 | DocumentCursor |
| CURSOR_CONTEXT_MISMATCH | 현재 API 종류 또는 종목과 다른 커서 재사용 | DocumentCursor |
| REQUEST_INVALID | 구체화되지 않은 입력 실패를 기존 invalid(field) 경계에서 처리하는 안전한 기본 사유 | DocumentFailure |

필수 HTTP 파라미터 누락과 int 타입 변환 실패는 MVC 경계의 REQUIRED/INVALID_VALUE fieldErrors로 처리한다.
일반 내부 IllegalArgumentException을 입력 400으로 일괄 처리하지 않는다.
사용자가 입력한 커서나 검색 문자열을 에러 문구에 반사하지 않는다.

## 저장소 접근 (503 또는 500)

| Reason | 발생 조건 | 검사 위치·복구 |
| --- | --- | --- |
| STORE_DISABLED | documents.store.enabled=false인 읽기 저장소 호출 | DocumentConfiguration. 설정 활성화·연결 준비 |
| STORE_TEMPORARILY_UNAVAILABLE | DatabaseFailures가 일시 장애로 확인한 연결·시간 초과 등 | Repository. 기존 조회 장애 503 |
| STORE_QUERY_FAILED | SQL 문법·없는 컬럼·권한·미분류 DB 오류 등 일시 장애로 확정하지 못한 경우 | Repository. 500, cause 보존, 자동 재시도 안 함 |

DB URL·자격 증명 등 설정 자체의 형식 오류는 설정 Bean 검증/기동 경계에서 확인한다.
기동 오류를 정상 조회의 빈 결과나 위 런타임 업무 예외로 숨기지 않는다.

## 저장된 뉴스·공시 자료 (503, retryable=false)

| Reason | 발생 조건 | 검사 위치 |
| --- | --- | --- |
| COMPANY_RECORD_INVALID | 회사 결과의 필수 필드 오류 또는 나머지 매핑 검증 실패 | 회사 RowMapper |
| NEWS_DOCUMENT_ID_INVALID | 뉴스 document_id가 소문자 64자리 hex가 아님 | 뉴스 RowMapper |
| NEWS_ORIGINAL_URL_INVALID | 원문 URL이 지원 HTTP(S) host·port·문자 프로필을 벗어남 | DocumentSourceValues |
| NEWS_PROVIDER_URL_INVALID | 공급자 URL이 같은 프로필을 벗어남 | DocumentSourceValues |
| NEWS_CONTENT_HASH_INVALID | 기사 공통 해시가 소문자 64자리 hex가 아님 | DocumentSourceValues |
| NEWS_SUMMARY_HASH_INVALID | 검색 스냅샷 해시가 null이 아니면서 소문자 64자리 hex가 아님 | DocumentSourceValues |
| NEWS_SUMMARY_TYPE_INVALID | 검색 설명이 있는데 provider-search-snippet 타입이 아님 | 뉴스 RowMapper |
| NEWS_SUMMARY_TOO_LONG | 검색 설명이 20,000자 초과 | 뉴스 RowMapper |
| NEWS_RECORD_INVALID | 위에서 구분되지 않은 뉴스 매핑의 IllegalArgumentException | 뉴스 Repository, cause 보존 |
| DISCLOSURE_RECEIPT_NO_INVALID | 공시 접수번호가 숫자 14자리가 아님 | 공시 RowMapper |
| DISCLOSURE_CORP_CODE_INVALID | 기업 고유번호가 숫자 8자리가 아님 | DocumentSourceValues |
| DISCLOSURE_DATE_INVALID | 공시 접수일이 null | 공시 RowMapper |
| DISCLOSURE_RECORD_INVALID | 위에서 구분되지 않은 공시 매핑의 IllegalArgumentException | 공시 Repository, cause 보존 |
| DOCUMENT_TITLE_INVALID | 뉴스/공시 제목 누락·공백·길이 상한 초과 | RowMapper. 뉴스 2,000/공시 1,000자 |
| DOCUMENT_TIMESTAMP_INVALID | 필수 게시·수집 시각 누락 | RowMapper |
| DOCUMENT_REVISION_INVALID | 수정 버전이 1 미만 또는 null을 읽어 0으로 매핑 | RowMapper |

선택적인 검색 설명·기업명·검색 관측 시각의 null은 기존 계약에 따라 허용한다.
조회 결과 0건은 200+빈 목록이다. 기사 본문/AI 요약 미제공, 새 기사 없음, 오래된 수집 시각만으로 별도 예외를 생성하지 않는다.
공시 정정은 수집 데이터의 접수번호/수정 계약이며 이 목록 조회 API가 임의로 추정하지 않는다.

## 구조·검증

- exception/DocumentFailure: HTTP 없는 enum·커스텀 예외·사유별 팩터리.
- controller/DocumentErrorCode: 기존 HTTP 상태·공개 안내·재시도 매핑.
- controller/DocumentErrors: 입력 필드 오류만 확장하고 나머지는 공통 처리기로 위임.
- domain: 요청 정규화·커서 검증. repository: 원천 매핑 검증·DB 오류 번역.
- 입력용/저장 데이터용 팩터리에 다른 종류의 Reason을 전달하면 구현 오류로 거절한다.

DocumentFailureReasonTests는 실제 입력 경로와 사유를 검사한다.
DocumentBoundaryContractTests는 공통 경계 42건과 추가 메타데이터 12건을 실제 RowMapper에 통과시킨다.
PostgresDocumentRepositoryFailureTests는 각 데이터셋의 일시/영구 DB 분류와 cause 보존을 검사한다.
실제 PG+MockMvc 검사는 영구 SQL·권한 오류 500, 저장 URL 오류 503, 기존 API·Swagger 계약을 검증한다.


## 2026-12-16 검증 결과

- 변경 전 세부 사유 회귀 검사: 52건 중 39건 실패로 기존 분류의 뭉개짐을 재현했다.
- 변경 후 실제 PG 포함 spotless:apply clean verify: 총 246건, 실행 229건 통과, 기존 환경 조건부 17건 제외, 실패/오류 0.
- 회사/뉴스/공시 오류의 기존 HTTP 분류와 공개 JSON 계약·Swagger·중앙 예외처리·ArchUnit을 함께 확인했다.
- Frontend #41의 커밋된 HEAD 82b10d4를 읽기 전용으로 확인한 파서 호환성 23건 통과. 프런트 변경은 발행하지 않았다.
- 공유 경계 fixture 42건의 버전·바이트는 유지했다. 추가 메타데이터 12건은 백엔드 매핑 사유를 검증하는 별도 테스트다.

### 성능 영향

동일 Windows/JDK21/로컬 격리 PG 환경, 동시성1 서비스+JDBC, 워밍업5+20표본이다.
변경 전 d0face0 코드와 변경 후를 같은 DocumentQueryPerformanceTests로 측정했다.
뉴스/공시 각 2만건/100종목, 페이지20, 회사 10만 법인/4천 종목/limit10, 모두 SQL1회·오류0/20이다.

| 대상 | 변경 전 p95 → 변경 후 p95 | 판단 |
| --- | --- | --- |
| 뉴스 첫/다음 | 13.527/15.639 → 10.598/10.366ms | 200ms 이내 |
| 공시 첫/다음 | 2.379/2.756 → 1.887/2.161ms | 200ms 이내 |
| 대표 회사 검색 | 56.277 → 40.725ms | 200ms 이내 |
| 고중복 회사 검색 | 272.211 → 238.903ms | 기존 200ms 목표 초과 유지 |

캐시·공유 호스트 변동이 있는 단일 비교라 속도 향상을 주장하지 않는다. SQL·인덱스·쿼리 수는 바꾸지 않았다.
[변경 전후 측정·실행계획](../evidence/documents-error-enum-performance.txt)을 보관했다.
이는 HTTP 부하·운영 동시성·실계좌 동작 검증이 아니다.
