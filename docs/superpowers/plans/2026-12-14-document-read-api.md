# 뉴스·공시 조회 API 구현 · #26

최신 backend develop a96626b 기반. 사용자 요청은 Spring API와 단계별 한글 커밋이며 frontend/알림/AI생성은 제외한다.

## 계약
- GET /api/v1/news?symbol=005930&limit=20&cursor=..., GET /api/v1/disclosures.
- 필수6자리 숫자/대문자 종목코드, limit1~100(기본20). 입력 검증 후 DB 조회.
- 뉴스는 publishedAt DESC, documentId DESC; 공시는 publishedDate DESC, receiptNo DESC. limit+1만 조회해 hasNext/nextCursor 생성, total count 없음.
- 커서는 버전·종류·symbol·정렬키를 제한 길이 Base64URL로 묶고 다른 종류/종목 재사용은400. 바인딩된 SQL만 사용한다.
- items: 제목·식별자·기업/종목·원천 게시시각/날짜·수집시각·출처·원문링크·revision. 뉴스는 요청symbol의 최신 검색 스냅샷 설명만 제공하고 snippet유형·검색어·관측시각·해시를 구분한다. 누락된 검색 스냅샷은 다른 종목 값으로 대체하지 않고 null로 반환한다.
- 공시 날짜만 있는 자료에 임의00:00 시각을 만들지 않는다.
- 새 API는 RFC9457 ProblemDetail + code/traceId/retryable,400입력/503저장소/500내부오류를 구분. 기존 시세오류형식은 유지.
- 스키마는 DATA소유, Spring에서 DDL·JPA·복사·Outbox쓰기를 하지 않음. 별도 PostgreSQL 드라이버+Hikari/JdbcTemplate 읽기 어댑터와 SELECT전용역할 사용.
- DB 미설정은 연결 없이 앱/Swagger 기동, 정상형식요청503. 빈목록은200.
- 페이지간 원천 정정은 스냅샷 격리 보장이 아니므로 새로고침/id기반 병합과 함께 사용한다.

## 단계와 검증
1. Query/cursor·페이지/읽기모델 계약 테스트 RED→GREEN, 계약 문서와 첫커밋.
2. 실제 PostgreSQL SELECT어댑터·독립읽기풀·설정/권한·동률/여러검색어/다른종목/잘못된소스 테스트 RED→GREEN, 단계커밋.
3. Controller/ProblemDetail/OpenAPI·기본연결없음·실제Swagger조회 테스트 RED→GREEN;전체verify.
4. 실제전용 *_test DB/합성데이터로 SQL계획·쿼리수·지연 검증. 목록20개p95 200ms 목표,워밍업후5표본이상. 운영원천은읽기만하며부하검사는테스트DB.
5. 읽기역할로 실제적재자료와Swagger기동확인,실행문서·최종리뷰/필요한수정·단계별한글커밋. 이번요청은커밋까지이며별도PR은요청시진행.

## 선택
기존 JdbcTemplate을 재사용해 DATA읽기계약을 소비한다. 새업무쓰기기능이 없어JPA/MyBatis를 도입하지 않는다.
뉴스 기사공통메타와 요청종목의 대표검색스냅샷은 SQL LATERAL로 한 번에 조회해 N+1을 피한다.
확인되지 않은 언론사 이름은 추측하지 않고 NAVER검색 공급자와원문URL을 제공한다.
