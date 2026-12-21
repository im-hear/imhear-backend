# 키움 모의 주문 준비

[계좌 연결](kiwoom-accounts.md) 후 로그인하고 패스키를 등록한 회원이 본인 계좌에서만 사용한다.
회원 DB에 Flyway V5를 적용한다. 계좌 식별자는 계좌 목록의 accountId를 사용한다.
모든 요청은 Bearer 인증이 필요하고 응답에는 Cache-Control: no-store가 적용된다.

## 1. 한도 확인

```http
GET /api/v1/accounts/{accountId}/order-capacity?symbol=005930&side=BUY&orderType=LIMIT&limitPrice=70000
```

- 국내 6자리 종목코드, BUY 또는 SELL, LIMIT 또는 MARKET을 받는다.
- LIMIT은 당일 하한가와 상한가 사이의 지정가가 필요하다. MARKET은 limitPrice를 생략한다.
- 금액과 수량은 원·주 단위 정수 문자열이다. 입력은 선행 0 없는 1~12자리 양수다.
- 응답은 요청 조건과 referencePrice, availableAmount, availableQuantity, fetchedAt(UTC)을 포함한다.
- 매수는 키움 모의 서버의 kt00011에서 현금 100% 한도와 미수 없는 한도 등을 비교해 작은 값으로 제한한다. 시장가 매수 가능 수량은 상한가로 계산한다.
- 매도는 kt00018의 매매 가능 수량만 사용한다. 미보유 시 0주이며 availableAmount는 해당 수량을 기준 단가로 환산한 값이다.

## 2. 초안 생성

```http
POST /api/v1/accounts/{accountId}/order-drafts
Content-Type: application/json
Authorization: Bearer <access-token>
X-CSRF-TOKEN: <GET /api/v1/auth/csrf 응답의 token>
Idempotency-Key: <새 UUID>

{"symbol":"005930","side":"BUY","orderType":"MARKET","quantity":"1"}
```

CSRF 쿠키도 함께 전송한다. 서버가 한도를 다시 조회하고 충족할 때만 저장한다.
200 응답에 주문 조건, draftId, accountId, version(1), status(DRAFT), referencePrice,
estimatedAmount, createdAt, expiresAt이 포함된다. 예상액은 지정가 또는 시장가 조회 당시 현재가에 수량을 곱하며 수수료와 세금을 제외한다.

## 3. 초안 확인

```http
GET /api/v1/accounts/{accountId}/order-drafts/{draftId}
```

회원·계좌별로 같은 키와 같은 요청을 재전송하면 유효기간 내 기존 초안을 반환한다.
같은 키로 다른 내용을 보내면 409, 만료 시각부터 조회·동일 요청 재시도는 410이다.
변경하거나 만료 후 다시 생성하려면 새 UUID를 사용한다. order.draft-ttl 기본값은 PT5M이고 1초~1시간 범위다.
만료해도 DB 행은 유지된다. 계좌 접근 권한은 조회와 재시도 때도 확인한다.

형식 오류는 400, 인증 누락은 401, 패스키 미등록 또는 CSRF 거절은 403, 접근할 수 없는 계좌·초안은 404,
가격 범위 또는 한도 초과는 422다. 증권사 검증 실패나 서비스 장애 시 502 또는 503을 반환한다.

초안은 자금·종목을 예약하지 않고 주문을 전송하지 않는다. 거래 시간, 거래 정지, 호가 단위, 체결가는 보장하지 않는다.
[모의주문 제출](paper-orders.md) 단계에서 초안에 결합한 패스키 재인증과 최신 한도 검증을 거친다.
