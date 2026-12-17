# 본인 작성 뉴스·공시 도메인 계층 정리 — #29

**Goal:** documents의 Controller/Service/Repository/DTO 책임을 분리하고 기존 API를 유지한다.
**Spec:** GitHub #29, 사용자가 첨부한 계층 구조 블로그 설명 및 #26의 기존 API 계약.
**Architecture:** domain/documents/controller, service, repository, dto, domain, exception, config. global/error는 도메인 공통 HTTP 경계다.
**Global constraints:** git blame HEAD 기준 documents 14개 Java 파일은 모두 Lee Jong Hyuck 작성이다. market는 혼합 작성이므로 패키지 이동/메서드 변경을 하지 않는다. 기존 SQL, URL, JSON, 날짜/커서/검색 계약을 유지한다. 기존 market JDBC 구현은 그대로다.

## Task 1: 계층 이동과 전역 오류 연결
Interfaces: 기존 공개 Controller 응답, DocumentStore 읽기 계약, #28 공통 처리기.
1. 계층 의존성 및 scoped Advice의 MVC 500/DB 영구 오류 테스트를 먼저 추가한다.
   Expected: 기존 독립 Advice·잘못된 503 분류 또는 새 패키지 부재로 실패.
2. documents의 본인 코드만 역할별 패키지로 이동하고 import·test·reflection 경로를 갱신한다.
3. DocumentErrors는 공통 처리기를 확장하고 400 필드 오류만 확장한다. 영구 DB 오류는 내부 실패로 원인을 보존한다. 별도 라우팅 Advice의 중복은 중앙 처리로 대체한다.
4. 실제 PostgreSQL을 포함한 verify.
   Expected: 기존 검색/목록/페이지/정렬/권한/오류 및 새 계층 검사 통과.
5. 커밋: [Refactor] #29: 본인 작성 뉴스·공시 도메인 계층 정리.

## Task 2: 기존 리뷰의 제공·소비 계약 고정
Interfaces: #26의 뉴스·공시 DTO, frontend #41의 런타임 파서.
1. URL 호스트/포트와 hash/corpCode의 잘못된 DB 값 및 소비자 경계 fixture를 먼저 검사한다.
   Expected: 기존 서버가 잘못된 URL/스칼라 값을 통과시켜 실패.
2. 계약 fixture를 양쪽 테스트에 연결하고 제공자/소비자 검증을 일치시킨다.
3. 본인 코드만 바뀌었는지 diff와 기존 API 호환·실제 DB·Windows/Linux 검증을 수행한다.
   Expected: 계약/필수 회귀 통과. 미검증 환경과 성능 한계를 별도로 기록한다.
4. 커밋: [Fix] #26: 뉴스·공시 응답의 URL과 식별자 계약 검증.

## Review Focus
- 동작 없는 이름 이동과 실제 책임 분리의 구분
- Controller가 JDBC/설정을 직접 참조하지 않고 Service가 HTTP를 소유하지 않는지
- 팀원 market/events/stream 파일의 구조가 변하지 않았는지
- scoped Advice가 중앙 MVC 5xx 및 DB 기본 500을 우회하지 않는지
- IDN/IPv6/포트/사용자 정보와 null 해시의 제공·소비자 일치
- 기존 API JSON·커서 및 1회 SQL 읽기 계약 보존

사용자 첨부 구조에 따라 공통은 global/config·error·common, 본인 기능은 domain/documents로 배치한다. global/common은 용도만 package-info로 기록했고 가짜 공통 응답/엔티티는 만들지 않았다. 본인 작성 Swagger 설정만 global/config로 이동했다.
