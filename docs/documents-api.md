# 종목 뉴스·공시 조회 API · #26

Spring은 DATA가 PostgreSQL에 적재한 자료를 SELECT 전용 계정으로 읽습니다.
수집기, 원본 파일 다운로드, 본문·AI 요약 생성, 알림 발송은 이 API의 범위에 포함하지 않습니다.

## 요청

| 경로 | 필수 | 선택 |
| --- | --- | --- |
| `GET /api/v1/news` | `symbol=005930` | `limit=20&cursor=...` |
| `GET /api/v1/disclosures` | `symbol=005930` | `limit=20&cursor=...` |

symbol은 숫자·대문자로 구성한 6자리 KRX 코드입니다. limit은 1~100, 기본 20입니다.
뉴스는 게시 시각·기사 ID, 공시는 접수일·접수번호 내림차순입니다.
날짜가 같아도 ID로 순서를 결정합니다. 서버는 limit+1건만 조회하며 전체 개수는 세지 않습니다.

응답 공통 형식:

```json
{
  "symbol": "005930",
  "items": [],
  "nextCursor": null,
  "hasNext": false
}
```

자료가 없으면 위와 같이 200을 반환합니다. 다음 페이지는 같은 API·symbol에 nextCursor를 그대로 보냅니다.
커서는 버전·종류·종목·정렬키를 담은 길이 제한 Base64URL입니다. 다른 종목이나 API에 재사용하면 400입니다.
페이지 사이 원천 정정·삭제까지 고정하는 스냅샷은 아닙니다. 클라이언트는 ID로 병합하고 새로고침 시 첫 페이지부터 읽습니다.

## 항목과 원천 정밀도

| 공통 항목 | 의미 |
| --- | --- |
| id | 뉴스 `naver-news:<64자리 document_id>`, 공시 `dart:<14자리 접수번호>` |
| symbol, companyName, title | 요청 종목, 기업명, 제목. 기업명이 없는 자료는 null |
| collectedAt | 기사 공통 메타데이터 또는 공시의 마지막 수집 시각, UTC ISO 8601 |
| source | 뉴스 `naver-api-hub`, 공시 `opendart`. 언론사를 추측하지 않음 |
| originalUrl | 기사 원문 또는 DART 접수번호별 공시 보기 링크 |
| revision | DATA가 관리하는 현재 문서 버전 |

뉴스에는 `publishedAt`(공급자 게시 시각), `providerUrl`, `contentHash`가 있습니다.
`summary`는 **요청 종목의 검색 결과 설명**이며 `summaryType="provider-search-snippet"`입니다.
기사 본문이나 AI가 생성한 요약으로 표시하지 않습니다.
동일 기사에 여러 검색어가 연결되면 해당 종목에서 가장 최근 관측한 스냅샷을 대표로 선택합니다.
관측 시각도 같으면 query_hash 내림차순으로 결정합니다. 다른 종목의 검색 설명을 빌려오지 않습니다.

`searchQuery`는 대표 검색어, `summaryObservedAt`·`summaryContentHash`는 그 검색 스냅샷의 시각·기사 공통 해시입니다.
최신 공통 메타와 검색 스냅샷은 서로 갱신 시점이 다를 수 있어 두 해시·시각을 분리합니다.
스냅샷이 없는 이전 자료는 summary와 관련 필드를 null로 반환합니다.

공시는 `receiptNo`, `corpCode`, `publishedDate`를 추가로 반환합니다.
접수일은 `YYYY-MM-DD` 날짜이므로 publishedAt이나 임의의 자정 시각을 만들지 않습니다.
이 목록 응답에는 공시 원본 파일·본문이 없습니다. originalUrl로 DART 문서를 확인합니다.

## 실패 응답

| HTTP | code | retryable | 의미 |
| --- | --- | --- | --- |
| 400 | INVALID_DOCUMENT_QUERY | false | 누락·잘못된 symbol/limit/cursor |
| 503 | DOCUMENTS_UNAVAILABLE | true | DB 비활성 또는 분류가 확인된 일시 연결·시간 초과 장애 |
| 503 | DOCUMENT_DATA_INVALID | false | 잘못된 URL·시각 등 저장 자료 점검 필요 |
| 500 | INTERNAL_ERROR | false | SQL 문법·컬럼·권한·미분류 DB 오류 또는 예상하지 못한 내부 오류 |

뉴스·공시 컨트롤러의 오류는 `application/problem+json`에 type/title/status/detail/instance와
code/traceId/retryable을 담습니다. 400에는 fieldErrors의 field/code/message를 추가하며
누락은 REQUIRED, 타입·형식 오류는 INVALID_VALUE, limit 범위 오류는 OUT_OF_RANGE로 구분합니다. X-Trace-Id 헤더와 traceId가 같고 Cache-Control은 no-store입니다.
정상 회사 검색·뉴스·공시 응답에도 Cache-Control: no-store를 적용합니다. instance는 요청 URL 대신 urn:uuid:<traceId>입니다.
SQL·연결 비밀번호·원천 응답을 에러에 노출하지 않습니다. 기존 시세 API의 오류 형식은 유지합니다.

## 저장소 연결

MySQL 시세 연결과 독립된 최대 4개(설정 범위 1~8)의 Hikari 풀을 사용합니다.
연결 대기·쿼리 제한은 각각 3초이며 JDBC 연결·소켓 제한도 적용합니다.
저장소 미설정은 앱·Swagger 기동을 막지 않으며 정상 조회 요청만 503입니다.

`config/documents.env.example` 또는 `.env.example`을 참고해 추적되지 않는 로컬 설정을 만듭니다.

```dotenv
DOCUMENTS_STORE_ENABLED=true
DOCUMENTS_DB_URL=jdbc:postgresql://127.0.0.1:15432/imhear_documents?sslmode=disable
DOCUMENTS_DB_USER=
DOCUMENTS_DB_PASSWORD=
DOCUMENTS_POOL_SIZE=4
```

이 URL은 로컬 Docker용입니다. 원격 DB는 네트워크 접근을 제한하고 서버 인증서를 검증하는
`sslmode=verify-full`과 해당 CA 설정을 사용합니다. 계정·비밀번호는 로컬 파일/배포 secret으로만 주입합니다.

관리자가 한 번 `config/document-reader.sql`의 database/reader_role/reader_password psql 변수를
안전한 secret 주입으로 지정해 실행합니다. 수집기 소유자나 DB 관리자를 Spring 계정으로 쓰지 않습니다.
허용 대상은 public의 다음 다섯 테이블에 대한 SELECT와 스키마 USAGE뿐입니다.

- naver_news_documents / naver_news_symbols / naver_news_search_snapshots
- dart_disclosures / dart_corporations

Spring에서 테이블·인덱스를 생성하거나 Outbox·수집 상태를 수정하지 않습니다.
권한 제한과 별도로 풀의 readOnly·default_transaction_read_only도 사용합니다.
새 문서 테이블·인덱스의 마이그레이션 책임은 DATA에 있습니다.

### PowerShell 실행

Spring은 dotenv를 자동으로 읽지 않습니다. 위 키만 담은 `.env.documents.local`을 프로세스 환경에 주입합니다.

```powershell
Get-Content .env.documents.local | Where-Object { $_ -match '^[A-Z_]+=' } | ForEach-Object {
    $entry = $_ -split '=', 2
    [Environment]::SetEnvironmentVariable($entry[0], $entry[1], 'Process')
}
.\mvnw.cmd spring-boot:run
```

Swagger `http://127.0.0.1:8080/swagger-ui/index.html`의 **뉴스·공시** 태그에서
symbol 005930으로 Try it out을 실행합니다. API_DOCS_ENABLED는 local에서 기본 true이고 배포 환경에서는 별도 설정합니다.

Docker에서는 `docker compose --env-file .env.documents.local up --build -d`로 주입하며,
호스트의 PostgreSQL을 쓰면 DOCUMENTS_DB_URL 호스트를 `host.docker.internal`로 바꿉니다.

## 검증

`./mvnw -B -ntp verify`는 DB 없이 입력·커서·페이지·오류·Swagger 계약을 검사합니다.
실제 PostgreSQL 테스트는 다음 환경 변수를 주입하고 같은 명령을 실행합니다.

| 환경 변수 | 용도 |
| --- | --- |
| DOCUMENTS_INTEGRATION=true | 실제 DB 테스트 활성화 |
| DOCUMENTS_TEST_URL | 반드시 이름이 _test로 끝나는 격리 DB의 JDBC URL |
| DOCUMENTS_TEST_OWNER_USER / PASSWORD | 테스트 스키마 생성·정리 전용 계정 |
| DOCUMENTS_TEST_READER_USER / PASSWORD | 별도 LOGIN 역할, 생성/쓰기/관리자 권한 없음 |

테스트가 임의 이름의 자기 스키마만 생성·삭제합니다. 실제 자료의 public 스키마에는 쓰지 않습니다.
다중 검색어/종목의 요약 분리, 동률 커서, 공시 날짜, HTTP 연결, 읽기 역할의 쓰기·비공개 테이블 접근 거부를 확인합니다.
CI는 임의 자격 증명의 일회용 PostgreSQL 17.12를 생성해 이 검사를 실행한 후 정리합니다.
운영 비밀값이나 별도 GitHub secret 등록이 필요하지 않습니다.

`DocumentQueryPerformanceTests`는 합성 뉴스 2만·공시 2만건/100종목에서 한 페이지당 SQL 1회,
limit 20, 첫 페이지와 다음 페이지의 p50/p95 및 EXPLAIN ANALYZE/BUFFERS를 기록합니다.
동시성 1의 서비스+JDBC 측정이며 HTTP 처리량·동시 부하 결과로 해석하지 않습니다.
공유 CI 머신의 순간 부하로 실패시키지 않고 실제 측정값과 200ms 목표를 보고서에서 비교합니다.
결과는 `var/document-performance.txt`, 확인한 로컬 결과는 [성능 기록](evidence/documents-api-performance.txt)에 있습니다.

전체 실행 결과와 최종 리뷰 보완 내역은 [검증 기록](evidence/documents-api-validation.md)을 확인하세요.

## 회사명으로 종목 찾기

`GET /api/v1/companies?query=삼성&limit=10` → `{query,items:[{symbol,companyName}],hasMore}`.
DART 기업 목록의 종목 코드가 있는 기업을 조회합니다. 수집 뉴스의 유무나 프런트 예시 종목 수와 무관합니다.
회사명 일부·코드 접두어, 띄어쓰기·대소문자·전각 정규화를 지원합니다. 네이버/NAVER, 엘지/LG,
에스케이/SK 접두어는 원문과 양방향 별칭을 함께 검색합니다. 원래 이름의 정확 일치를 우선합니다. 모든 회사의 별칭·오타를 추정하는 검색은 아닙니다.

query는 필수이며 원문/정규화 후 최대100자, 제어 문자/빈 검색은400입니다. limit은 기본10,1~100입니다.
검색어의 `%`, `_`, `!`는 와일드카드가 아닌 문자로 취급하고 SQL 파라미터로 바인딩합니다.
최대 limit+1개로 hasMore를 계산하며 코드별 최신 수정일(동률은 법인번호) 행을 대표로 선택합니다.
정확 일치→이름 접두어→이름 부분 일치 순이며 코드 없는 법인은 제외합니다.
이 원천에는 거래 가능 여부·시장 구분을 보증하는 상태 정보가 없으므로 임의로 만들지 않습니다.

응답을 선택한 symbol로 기존 뉴스·공시를 조회합니다. 기업 검색 성공과 자료 존재 여부는 별개입니다.
기존 SELECT 역할·연결 풀을 재사용하고 외부 DART API 호출·DB 쓰기·마이그레이션은 없습니다.
Swagger의 같은 뉴스·공시 그룹에서 query로 실행할 수 있습니다.

## 회사명 검색의 기술 스택과 구현 기법

2026-12-14의 `pom.xml`과 실제 구현 기준입니다. 회사 이름을 종목 코드로 찾은 뒤,
그 코드로 기존 뉴스·공시 API를 조회하는 두 단계 구조입니다. 수집 데이터의 연결 키가 종목 코드이므로
회사 이름 표기가 달라도 같은 기업의 자료를 조회할 수 있습니다.

| 영역 | 사용 기술 | 이 기능에서 맡은 역할 |
| --- | --- | --- |
| 실행·API | Java 21 LTS, Spring Boot 4.0.10, Spring MVC | `GET /api/v1/companies` 입력 검증과 JSON 응답 |
| DB | PostgreSQL, 수집기의 `dart_corporations` | 회사명·법인번호·종목 코드·수정일을 검색 기준으로 사용 |
| SQL 접근 | Spring JDBC `NamedParameterJdbcTemplate` | 이름 있는 파라미터 바인딩으로 SQL과 검색값 분리 |
| 연결 관리 | HikariCP, PostgreSQL JDBC, SELECT 전용 역할 | 기존 문서 조회 풀 재사용, 읽기 권한과 대기·쿼리 시간 제한 |
| API 계약 | Java record DTO, Spring `ProblemDetail`, springdoc-openapi 3.0.3 | 타입별 응답, 필드 오류·traceId, Swagger 문서 |
| 검증 | JUnit Jupiter, MockMvc, 실제 PostgreSQL 격리 테스트 | 정규화·별칭·SQL·HTTP 계약 및 읽기 권한 검증 |

PostgreSQL 17.12는 실제 DB/CI 검사에 사용한 버전입니다. 운영 DB의 버전을 이 문서만으로 확정하지 않습니다.
의존성 버전 선언은 [pom.xml](../pom.xml), 실행 환경은 [README](../README.md)를 기준으로 확인합니다.

### 검색값 정규화와 별칭

[CompanyQuery](../src/main/java/com/imhear/backend/domain/documents/domain/CompanyQuery.java)는
표시용 query와 내부 검색용 term/alias를 나눕니다.

1. Java `Normalizer.Form.NFKC`로 전각 영문 등 호환 문자를 정규화합니다. `ＳＫ`를 `SK`로 맞추는 방식입니다.
2. 내부 검색값은 공백을 제거하고 `Locale.ROOT` 소문자로 바꿉니다. `삼성 전자`, `sk 하이닉스`를 같은 기준으로 비교합니다.
3. `네이버↔naver`, `엘지↔lg`, `에스케이↔sk` 접두어는 원문을 유지한 채 별도 검색값을 만듭니다.
   한글 원래 이름이 검색에서 사라지지 않도록 두 값을 함께 조회합니다.
4. DB 회사명에도 PostgreSQL `normalize(..., NFKC)`, `regexp_replace`, `lower`를 적용해 비교 기준을 맞춥니다.

### PostgreSQL 조회·정렬

[PostgresDocumentRepository.companies](../src/main/java/com/imhear/backend/domain/documents/repository/PostgresDocumentRepository.java)의
CTE는 대표 회사 행 선택과 검색값 생성을 나눕니다.

| 기법 | 적용과 이유 |
| --- | --- |
| `DISTINCT ON` | 같은 종목 코드의 여러 법인 행 중 수정일 최신, 동률이면 법인번호 내림차순으로 한 행 선택. 수정일 null은 뒤에 배치 |
| `COLLATE "C"` | 종목 코드·법인번호의 ASCII 식별자 정렬을 일관되게 유지 |
| `LIKE` | 회사명 부분 일치, 종목 코드 접두어 일치. 정규화된 원문과 별칭을 함께 비교 |
| `ORDER BY CASE` | 원문/코드 정확 일치 → 별칭 정확 일치 → 원문 접두어 → 별칭 접두어 → 나머지 부분 일치 |
| 정렬 동률 해소 | 검색 이름 길이·검색 이름·코드 순으로 결과 순서를 결정 |
| 바인딩과 `ESCAPE '!'` | 검색값을 바인딩하고 `%`, `_`, `!`를 문자로 이스케이프해 와일드카드 확장을 방지 |
| `LIMIT limit + 1` | 한 번의 SQL로 최대 결과 수와 `hasMore` 판단. 전체 결과 개수 쿼리를 추가하지 않음 |

회사 검색의 `hasMore`는 이름을 더 입력하도록 안내하기 위한 값입니다.
선택한 코드의 뉴스·공시 목록은 기존의 커서 기반 페이지 조회를 그대로 사용합니다.
검색 요청마다 이미 저장된 기업 목록을 읽으며, 이 경로에서 외부 제공자 호출이나 수집 작업을 시작하지 않습니다.

### 책임과 검증 경계

Controller는 HTTP 계약, `CompanyQuery`는 입력 정책, `DocumentService`는 결과 크기와 응답 구성,
`DocumentRepository` 구현은 SQL을 담당합니다. 기존 문서 도메인 안에서 이 경계를 재사용했습니다.
[DocumentConfiguration](../src/main/java/com/imhear/backend/domain/documents/config/DocumentConfiguration.java)의
읽기 전용 풀 설정과 DB 역할의 SELECT 권한을 함께 적용합니다. 풀의 readOnly 설정만으로 권한을 보장하지 않습니다.

실제 PG 테스트는 호출별 격리 스키마에서 중복 코드·한글/영문 원문·특수문자·이름 정렬을 검증했습니다.
성능은 `EXPLAIN (ANALYZE, BUFFERS)`와 한 요청 SQL 수, p50/p95로 측정했습니다.
고중복 스트레스의 목표 초과, 실제 DB 검색과 Linux 확인 결과는
[회사명 검색 검증 기록](evidence/company-search-validation.md)에 구분해 남겼습니다.
현재 카탈로그의 과거 법인·종목 포함 여부는 거래 가능 종목의 판단과 분리해야 합니다.

이번 기술 설명 추가는 문서 변경이며 실행 경로·의존성·SQL은 바꾸지 않습니다.
성능 재측정은 해당 없음이며 위 검증 기록의 기존 측정 결과를 인용합니다.

## develop 전역 예외처리 통합 (2026-12-16)

업무 실패는 HTTP 없는 DocumentFailure(BusinessException)와 Reason(BusinessErrorCode)에 정의합니다.
API 상태·한국어 안내·재시도 여부는 DocumentErrorCode를 ApiProblemCatalog Bean으로 등록해 중앙 처리기에 연결합니다.
DocumentErrors는 문서 입력의 안전한 fieldErrors만 확장하고, 나머지 업무 오류와 MVC 5xx 처리는 공통 경계를 사용합니다.
DB 미분류·영구 오류를 일시 장애로 바꾸지 않습니다. 잘못된 저장 데이터의 기존 503/retryable=false 계약은 유지합니다.

출처 URL의 host·port, contentHash·summaryContentHash, corpCode는 [경계 계약](engineering/documents-boundary-contract.md)을 따릅니다.
계층 배치와 적용 범위는 [문서 도메인 구조](engineering/documents-domain-layers.md), 이번 재검증은 [PR 재개 기록](evidence/documents-pr27-revalidation.md)을 확인하세요.

세부 실패 사유 27종과 실제 검증 위치·복구 정책은 [뉴스·공시 예외 사유](engineering/documents-errors.md)를 따릅니다. 공개 오류 코드는 유지하며 세부 Reason을 사용자 응답에 추가하지 않습니다.
