# 패스키로 키움 모의주문 제출

회원 DB에 Flyway V6를 적용하고 [패스키](passkey-auth.md)와 [키움 모의계좌](kiwoom-accounts.md)를 설정한다.
서버에서 ORDER_PAPER_ENABLED=true를 지정해야 새 승인을 시작하고 제출할 수 있다.
기본값은 false이며 기존 실행 기록 조회는 가능하다. 연결 파일의 계좌 ID는 재사용하거나 다른 계좌로 변경하지 않는다.
실거래 주소를 받지 않는다. [키움 REST API](https://openapi.kiwoom.com/m/guide/apiguide)의 국내 주식 매수 kt10000, 매도 kt10001을 모의 서버에서만 사용한다.

## 요청 순서

[초안](order-drafts.md)을 조회하고 계좌, 종목, 방향, 수량, 가격 유형과 지정가 또는 추정액을 보여 준다.
시장가는 조회한 단가와 체결가가 달라질 수 있다고 알린다. 사용자 확인 후 다음 요청을 보낸다.

기본 경로는 `/api/v1/accounts/{accountId}/order-drafts/{draftId}`이다.
모든 요청은 본인 Bearer 토큰과 등록된 패스키가 필요하다. POST에는 CSRF 쿠키와 X-CSRF-TOKEN을 포함한다.
계좌 POST 본문은 최대 16 KiB다.

1. POST `/approval/options`를 빈 본문으로 호출한다. 응답의 ceremonyId와 publicKey를 받아 기존 패스키 로그인 방식으로 navigator.credentials.get을 호출한다. 사용자 확인이 필수다.
2. POST `/execute`에 JSON 객체 `{"ceremonyId":"…","credential":{…}}`를 전송한다. credential은 직전 WebAuthn 인증 결과다. 주문 조건은 서버가 초안에서만 읽는다. 인증은 최대 60초이며 초안의 만료를 연장하지 않는다. 회원·세션·계좌·초안 ID·버전·주문 조건·생성 및 만료 시각이 모두 일치해야 한다.
3. GET `/execution`으로 서버에 저장된 최신 제출 기록을 확인한다. 초안 만료 뒤에도 가능하다. 연결이 끊기면 이 조회를 먼저 사용한다. 조회 404는 아직 저장된 기록이 없다는 의미로, 진행 중인 요청의 실패를 보장하지 않는다.

응답은 draftId, status, orderNumber(접수 시 문자열), updatedAt(UTC)을 포함한다.

| status | 제출 응답 | 의미 |
| --- | --- | --- |
| ACCEPTED | 200 | 증권사가 주문번호를 반환했다. 체결 여부는 별도 확인한다. |
| REJECTED | 200 또는 전송 전 오류 | 명시적 거절 또는 전송 전 검증 실패. 기존 초안은 재전송하지 않는다. |
| SUBMITTING | 202 | DB 선점 완료. 전송 중이거나 완료 기록을 저장하지 못했다. |
| UNKNOWN | 202 | 응답 유실 또는 모순으로 접수 여부를 확인할 수 없다. |

## 중복과 장애 처리

- 실행의 멱등 키는 초안 ID다. 같은 초안의 재요청에는 기존 기록만 반환한다. 다른 초안으로 새 주문을 생성해도 이전 주문을 취소하지 않는다.
- 웹 인증과 DB 선점이 끝난 뒤 증권사 계좌를 대조하고 매수 한도 또는 매도 가능 수량을 다시 확인한다. 전송 직전에 만료를 재확인한다. 한도 초과는 422, 만료는 410이다. 비활성은 503이다.
- V6의 선점과 각 결과 변경은 해당 Outbox 행과 함께 커밋된다. 외부 HTTP 요청은 DB 트랜잭션 밖에서 단일 제출한다. 이벤트 발행기와 체결 동기화는 포함하지 않는다.
- SUBMITTING과 UNKNOWN은 같은 계좌의 다른 제출도 409로 차단한다. 결과가 불명확하면 자동으로 재전송하거나 잠금을 해제하지 않는다. 키움 모의투자 주문 내역을 직접 대조해야 하며 자동 복구 API는 없다. 기록 조회는 키움 체결 내역을 실시간 조회하지 않는다.
- 키움으로 보내지 않고 확인하려면 로컬 테스트 DB와 Redis, Mailpit을 구성한 후 MEMBER_INTEGRATION=true로 PasskeyIntegrationTests, ExecutionStoreIntegrationTests를 실행한다. 패스키 HTTP 통합 검사는 AccountService를 모의 객체로 대체하고 KiwoomAccountClientTests는 로컬 HTTP 서버로 전송 내용을 확인한다.
