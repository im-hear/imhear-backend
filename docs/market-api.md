# 파이프라인 시세 읽기 API v1

연결 이슈: #5, im-hear/imhear-frontend#16. KIS 원천을 직접 재조회하거나 계좌·주문을 실행하지 않는다.
DATA의 `processing_latest` / `processing_bars` 및 Redis hash payload를 소비한다. 테이블 마이그레이션·쓰기·캐시 복구는 DATA 소유다.

## HTTP 계약

- `GET /api/v1/quotes/{symbol}`: 6자리 종목 코드. `schemaVersion=1`, 서버 설정 dataset, symbol, price(양의 정수 원화 문자열), currency=KRW, 원천 eventTime인 asOf, receivedAt, eventId, source=kis-ticks, status, sample, coverage=unknown, maxAgeSeconds, policyVersion=provisional-v1, previousClose=null.
- status는 fresh/stale/future/sample. 기본 30초는 DATA의 임시 표시 정책을 맞춘 설정값이며 장 운영 상태·주문 허가가 아니다. 휴장·장외를 임의로 추론하지 않는다. 이전 종가·등락은 원천 계약이 없어 생성하지 않는다.
- `GET /api/v1/bars/{symbol}?start=2026-12-03T00:00:00Z&end=2026-12-03T01:00:00Z&intervalMinutes=5`: offset 포함 시각, [start,end), 최대 7일, 1/5/15/30/60분. 양 끝은 UTC 간격 경계에 맞춘다.
- 분봉 응답: schemaVersion/dataset/symbol/start/end/intervalMinutes/source/coverage/sample/bars. 각 봉은 start/intervalSeconds, open/high/low/close(원화 문자열), volume(정수), revision(불투명 문자열), observedMinutes, source/status=provisional/coverage=unknown.
- 빈 봉을 생성하지 않는다. 빈 범위는 bars=[]이며 미수집·거래 없음·완전한 이력을 구분할 근거가 없다는 안내를 제공한다. 마지막 관측 분을 확정 봉으로 표시하지 않는다.
- revision은 구성 분봉 start/version의 SHA-256이다. Python CLI revision과 동일 알고리즘/값을 보장하지 않으며 값의 대소로 순서를 비교하지 않는다. 같은 API의 이전 revision과 달라졌는지만 비교한다.
- 읽기 API는 `Cache-Control: no-store`. dataset은 요청 파라미터로 받지 않는다.

## 실패

400 INVALID_MARKET_QUERY: 잘못된 코드·간격·범위·시각. 404 QUOTE_NOT_FOUND: 원천 조회 성공이나 시세 없음. 503 MARKET_UNAVAILABLE: 미연결/저장소 장애/손상된 payload. 오류는 code/message만 반환하며 내부 예외/설정을 노출하지 않는다.

캐시 없음/장애/잘못된 종목·payload는 DB로 폴백한다. stale 캐시는 DB에서 갱신을 시도하되 DB 장애 시 원천 시각을 보존한 stale 값만 제공한다. 실패를 0원·fixture·현재 시각으로 대체하지 않는다. API에는 거래 허용 플래그가 없다.

## 범위

이번 기능은 공개 시장 시세 조회다. 원천 이용 범위·공개 배포 정책은 출시 전 확인한다. 계좌 접근/인증·주문·뉴스·과거 일봉 병합은 후속이다. frontend의 다른 페이지가 예시인 상태와 종목 상세의 연결 상태를 명확히 구분한다.
