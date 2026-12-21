# 패스키로 키움 모의주문 제출

회원 DB에 Flyway V8까지 적용하고 [패스키](passkey-auth.md)와 [키움 모의계좌](kiwoom-accounts.md)를 설정한다.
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
2. POST `/execute`에 `Idempotency-Key` 헤더 한 개와 JSON 객체 `{"ceremonyId":"…","credential":{…}}`를 전송한다. credential은 직전 WebAuthn 인증 결과다. 주문 조건은 서버가 초안에서만 읽는다. 인증은 최대 60초이며 초안의 만료를 연장하지 않는다. 회원·세션·계좌·초안 ID·버전·주문 조건·생성 및 만료 시각이 모두 일치해야 한다.
3. GET `/execution`으로 서버에 저장된 최신 제출 기록을 확인한다. 초안 만료 뒤에도 가능하다. 연결이 끊기면 이 조회를 먼저 사용한다. 조회 404는 아직 저장된 기록이 없다는 의미로, 진행 중인 요청의 실패를 보장하지 않는다.

응답은 draftId, status, orderNumber(접수 시 문자열), updatedAt(UTC)을 포함한다.
전송 전 실패를 기록한 경우 GET 응답에 failureCode도 포함한다. 이때 동일 초안의 POST 재요청은 동일한 HTTP 오류 상태와 업무 오류 코드를 돌려준다. traceId는 매 요청마다 달라질 수 있다.
브라우저가 초안 ID를 잃은 경우 GET `/api/v1/accounts/{accountId}/pending-execution`으로 진행 중이거나 미확정인 한 건을 조회한다. 204는 해당 시점에 미확정 행이 없다는 의미다. 이미 접수된 주문의 부재나 새 주문의 안전을 보증하지 않는다.

| status | 제출 응답 | 의미 |
| --- | --- | --- |
| ACCEPTED | 200 | 증권사가 주문번호를 반환했다. 체결 여부는 별도 확인한다. |
| REJECTED | 200 또는 전송 전 오류 | 전송 전 검증 실패 또는 기존 거절 기록. 기존 초안은 재전송하지 않는다. |
| SUBMITTING | 202 | DB 선점 완료. 전송 중이거나 완료 기록을 저장하지 못했다. |
| UNKNOWN | 202 | 응답 유실·형식 불일치·미접수를 보증할 수 없는 증권사 오류. 자동 재시도 금지. |

## 실행 요청 키

```http
POST /api/v1/accounts/{accountId}/order-drafts/{draftId}/execute
Idempotency-Key: 68401d4e-c8e9-4d4a-8921-cbda115cb125
Authorization: Bearer <access-token>
X-CSRF-TOKEN: <csrf-token>
Content-Type: application/json
```

클라이언트는 사용자가 실행을 확인할 때 새 UUID를 만들고 같은 실행의 재시도에 재사용한다. 초안 생성 키와 실행 키는 독립적이다. 승인 옵션 발급과 GET에는 키가 필요 없다. 기존 실행 클라이언트도 헤더를 추가해야 한다.

| 같은 회원의 실행 요청 | 결과 |
| --- | --- |
| 헤더 누락·중복·잘못된 UUID | 400 ORDER_INVALID_INPUT |
| 같은 키와 같은 초안 | 저장된 최신 상태 또는 최초 전송 전 오류 재현 |
| 같은 키와 다른 계좌·초안 | 본인 계좌 확인 후 409 ORDER_IDEMPOTENCY_CONFLICT |
| 새 키와 기존 실행 초안 | 새 키도 같은 초안에 연결하고 기존 결과만 반환 |
| 새 키와 새 초안 | 인증과 선점 성공 시에만 제출 |

같은 실행인지 판별할 때 회원과 계좌, 변경할 수 없는 초안 ID를 비교한다. 재인증마다 달라지는 ceremonyId와 서명은 비교 대상에서 제외한다. 다른 회원은 동일 UUID를 독립적으로 사용할 수 있다. 키는 실행 기록과 함께 보존하며 초안 만료 시 삭제하지 않는다. V8 이전 실행은 최초 POST 재요청 때 키를 연결한다.

## 오류 응답

주문과 계좌의 업무 오류는 OrderError·AccountError에서 정의하고 공통 처리기가 HTTP 상태, code, traceId, retryable을 담은 application/problem+json으로 변환한다. 형식이 깨진 JSON 등 MVC 요청 오류는 400 INVALID_REQUEST다. 패스키 실패와 CSRF 차단은 회원 인증 오류 계약을 따른다.

- 키 재사용 충돌은 ORDER_IDEMPOTENCY_CONFLICT, 다른 초안이 계좌를 선점한 경우는 ORDER_ACCOUNT_BUSY다. 둘 다 409이며 자동으로 새 키를 발급해 재전송하지 않는다.
- 증권사 사전 조회가 불가능해 전송하지 못하면 503 ORDER_PREFLIGHT_UNAVAILABLE를 반환한다. 조회 전용 API와 달리 실행의 retryable은 false다.
- 결과 저장이 불확실하면 503 ORDER_RESULT_UNCONFIRMED로 안내한다. 증권사 응답이 불확실하되 UNKNOWN을 저장했다면 202다. 두 경우 모두 먼저 실행 기록을 확인한다.
- 일반 일시 DB 장애는 503 DEPENDENCY_UNAVAILABLE, 분류할 수 없는 결함은 500 INTERNAL_ERROR다. 내부 원인, 요청 키, 서명을 응답에 노출하지 않는다.

## 중복과 장애 처리

- V8의 order_execution_keys 기본 키는 (member_id, request_key)다. 최초 실행 키, 초안별 실행 행, 선점 이벤트를 한 트랜잭션에서 저장한다. 인증 실패·만료·다른 초안의 계좌 선점으로 실행이 시작되지 않으면 키도 소진하지 않는다.
- 단일 JVM에서는 같은 초안에 대한 패스키 검증과 선점 구간에만 잠금을 사용한다. 서버 간 중복 전송은 MySQL의 회원 행 잠금, 초안 기본 키와 계좌별 미확정 유일 제약으로 막는다. 외부 전송은 모든 잠금을 해제한 뒤 진행한다. 다른 서버가 같은 인증을 소비하고 아직 선점하지 않았다면 재인증 오류가 발생할 수 있으므로 실행 기록부터 조회한다.
- 웹 인증과 DB 선점이 끝난 뒤 증권사 계좌를 대조하고 매수 한도 또는 매도 가능 수량을 다시 확인한다. 전송 직전에 만료를 재확인한다. 한도 초과는 422, 만료는 410이다. 비활성은 503이다.
- V6의 선점과 각 결과 변경은 해당 Outbox 행과 함께 커밋된다. 외부 HTTP 요청은 DB 트랜잭션 밖에서 단일 제출한다. 이벤트 발행기와 체결 동기화는 포함하지 않는다.
- SUBMITTING과 UNKNOWN은 같은 계좌의 다른 제출도 409로 차단한다. 결과가 불명확하면 자동으로 재전송하거나 잠금을 해제하지 않는다. 키움 모의투자 주문 내역을 직접 대조해야 하며 자동 복구 API는 없다. 기록 조회는 키움 체결 내역을 실시간 조회하지 않는다.
- 키움으로 보내지 않고 확인하려면 로컬 테스트 DB와 Redis, Mailpit을 구성한 후 MEMBER_INTEGRATION=true로 PasskeyIntegrationTests, ExecutionStoreIntegrationTests를 실행한다. 패스키 HTTP 통합 검사는 AccountService를 모의 객체로 대체하고 KiwoomAccountClientTests는 로컬 HTTP 서버로 전송 내용을 확인한다.

## 무엇을 보장하는가

같은 매수 버튼을 두 번 눌렀을 때 **같은 의도를 같은 키로 식별하는 것**은 클라이언트와 서버의 공동 책임이다. 초안 생성은 회원·계좌·Idempotency-Key 조합으로 한 건만 저장한다. 동일 키에 다른 조건이 오면 409다. 실행은 초안 ID를 사용하므로 새 인증 요청을 발급받아도 같은 초안으로 두 번 제출할 수 없다. 종목과 수량이 같아도 서로 다른 초안과 다른 실행 키를 사용하면 별개 주문이 될 수 있다.

```mermaid
sequenceDiagram
    participant A as 승인 요청
    participant S as Spring
    participant D as MySQL
    participant K as 키움 모의 서버
    A->>S: 초안 ID와 패스키 서명
    S->>S: 소유자·세션·초안·일회 인증 확인
    S->>D: T1 실행 키·초안 선점·SUBMITTING 이벤트 커밋
    alt 선점 실패
        D-->>S: 기존 초안 결과 또는 다른 초안과 경합
        S-->>A: 기존 결과 또는 409
    else 선점 성공
        S->>K: 계좌 및 최신 한도 확인
        opt 한도와 유효기간 충족
            S->>K: 주문 본문 한 번 전송
        end
        S->>D: T2 SUBMITTING 조건부 갱신과 결과 이벤트 커밋
        S-->>A: 저장한 결과 또는 확인 필요
    end
```

| 장애가 발생한 시점 | 남는 상태와 다음 동작 | 검증 방법 |
| --- | --- | --- |
| 같은 초안과 같은 서명으로 HTTP 100건 동시 제출 | 키 1개 공유, 키 100개 각각 사용 시나리오별 증권사 대역 호출 1회 | PasskeyIntegrationTests의 hundredConcurrentExecutions 두 시나리오 |
| 한 회원의 서로 다른 계좌·초안 100개가 같은 실행 키로 경합 | 실행·키·선점 이벤트 각 1건, 충돌 99건 | ExecutionStoreIntegrationTests.oneHundredAuthorizedDraftsCompetingForSameMemberKeyCommitOnlyOneExecution |
| 키 저장 제약 위반 | 선점과 이벤트도 함께 롤백 | ExecutionStoreIntegrationTests.failedKeyInsertRollsBackClaimAndOutbox |
| 4개 초안을 16개 요청이 동시 선점 | 동일 계좌의 승자 1건과 선점 이벤트 1건 | ExecutionStoreIntegrationTests.contentionAcrossDraftsKeepsOneClaimAndOneEvent |
| 증권사 응답 대기 중 같은 승인 재전송 | 202 SUBMITTING. 완료 뒤에는 최초 주문번호 반환 | PasskeyIntegrationTests.replayWhileBrokerIsPendingReadsCommittedClaimThenFinalReceipt |
| 주문 본문을 수신한 직후 연결 종료 | UNKNOWN. HTTP 본문 재구독 차단, 다음 주문도 차단 | KiwoomAccountClientTests 및 PasskeyIntegrationTests.lostBrokerResponseBlocksAnotherDraftAndNeverResends |
| 결과 이벤트 중복 삽입 | T2 전체 롤백. 선점은 유지되고 계좌 잠금도 유지 | ExecutionStoreIntegrationTests.duplicateResultEventRollsBackResultAndPendingAccountRelease |
| T2 커밋 확인 응답 유실 | 저장 결과와 수신한 상태·주문번호·오류 코드를 비교 후 반환 | PaperOrderServiceTests.commitAckLostReadsDurableReceiptWithoutSecondWrite |
| 전송 뒤 프로세스 중단 가정 | 새 서비스 인스턴스가 DB의 선점을 읽고 초안 만료 후에도 재전송하지 않음 | ExecutionStoreIntegrationTests.interruptedAfterDispatchFreshServiceReadsCommittedClaimEvenAfterExpiry |

T2에서 일시적인 DB 오류가 발생하고 재조회 결과가 여전히 SUBMITTING이면 트랜잭션 밖에서 20~60ms 대기 후 **로컬 결과 저장만 한 번** 더 시도한다. 확정하지 못한 경우 503 ORDER_RESULT_UNCONFIRMED를 반환한다. 키움 호출은 재시도 범위 밖에 있다. T1 직후 중단되면 전송이 0회일 수도 있다. 외부 증권사와 DB 사이의 정확히 한 번 처리를 보장하지 않는다.

## 장애 대응과 배포

1. 전송을 끄고 기존 실행 요청이 끝난 뒤 V8까지 순서대로 적용한다. 이전 버전과 새 버전이 동시에 주문을 제출하지 않게 한다. 기존 Outbox의 선점 토큰을 채우고 필수 열로 전환하므로 V6 쓰기 프로세스와 혼용하지 않는다. 마이그레이션 실패 시 기존 데이터와 제약을 대조한다.
2. 아래 집계로 장기 미확정 건과 이벤트 누락을 확인한다. 서버 시각은 UTC를 사용한다. 정상적인 요청 처리 시간도 포함되므로 지연만으로 재전송하거나 잠금을 삭제하지 않는다.
3. 미확정 건은 접근 권한이 있는 담당자가 계좌·종목·방향·수량·가격·시간과 키움 주문 내역을 대조한다. 조건이 같은 주문이 여러 건이면 임의로 매칭하지 않는다. 이 버전은 미확정 상태를 자동 해제하지 않는다. 증권사 오류 코드가 미접수를 보증한다고 확인되기 전에는 오류 메시지만으로 거절을 추정하지 않는다.

```sql
SELECT status, COUNT(*) AS outstanding, MIN(updated_at) AS oldest
FROM order_executions
WHERE pending_account IS NOT NULL GROUP BY status;

SELECT COUNT(*) AS inconsistent
FROM order_executions e
LEFT JOIN order_execution_outbox c
  ON c.draft_id = e.draft_id AND c.status = 'SUBMITTING'
LEFT JOIN order_execution_outbox r
  ON r.draft_id = e.draft_id AND r.status = e.status
WHERE c.draft_id IS NULL OR r.draft_id IS NULL;
```

### 재현

JDK 21, 로컬 테스트 전용 MySQL 8.4·Redis·Mailpit 환경을 사용한다. 키움 계좌 파일은 필요하지 않다.
실제 서버 종료 대신 테스트에서 전송 직후 예외 처리와 결과 저장을 건너뛰고 서비스 객체를 다시 생성한다. 커밋 응답 유실은 저장소 대역으로, DB 제약과 롤백은 실제 MySQL로 검증한다.

```sh
./mvnw -B -ntp verify
MEMBER_INTEGRATION=true ./mvnw -B -ntp -Dtest=PasskeyIntegrationTests,ExecutionStoreIntegrationTests,DraftStoreIntegrationTests test
```

## 당일 주문·체결 확인

`GET /api/v1/accounts/{accountId}/orders`는 등록된 패스키가 있는 회원이 본인 계좌로만 호출한다.
서버가 한국 시간으로 조회일을 정하고 키움 모의 서버의 계좌번호를 대조한 뒤 kt00007을 연속 조회한다.
실행 기능이 꺼져 있어도 사용할 수 있다. 응답은 저장하지 않는다.

```json
{
  "accountId": "00000000-0000-4000-8000-000000000001",
  "date": "2026-12-21",
  "orders": [
    {
      "orderNumber": "0000123",
      "symbol": "005930",
      "side": "BUY",
      "quantity": 3,
      "price": 0,
      "filledQuantity": 1,
      "remainingQuantity": 2,
      "status": "PARTIAL"
    }
  ]
}
```

- `price`는 주문 단가다. 시장가 주문은 0일 수 있다. 체결 금액 계산에 사용하지 않는다.
- 같은 계좌와 영업일의 접수 번호를 대조한다. 분할 체결로 같은 번호의 행이 여러 개일 수 있어 원본 행을 유지한다.
- 주문이 없으면 빈 배열을 반환한다. 페이지 중간에 실패하면 부분 결과를 반환하지 않는다.
- 잔량 0만으로 전량 체결을 판정하지 않는다. 주문번호가 없는 실행은 조건이 같은 행이 있어도 자동으로 연결하지 않는다.
  빈 결과 역시 미접수 증거가 될 수 없으므로 조회는 실행 상태와 계좌 잠금을 변경하지 않는다.

### 수량에 따른 행 상태

| 상태 | 조건 |
| --- | --- |
| OPEN | 전체 주문 수량이 잔량으로 남음 |
| PARTIAL | 체결량과 잔량이 모두 양수이고 합계가 주문 수량과 일치 |
| FILLED | 체결량이 주문 수량과 일치하고 잔량이 없음 |
| UNCONFIRMED | 체결량과 잔량 합계가 주문 수량보다 작아 취소·정정 등을 구별할 수 없음 |

수량은 주 단위 정수, 가격은 원 단위 정수다. 주문번호는 앞자리 0을 유지한다.
체결량과 잔량의 합이 주문 수량을 초과하거나 같은 주문번호의 종목·방향·단가·주문 수량이 다르면 전체 조회를 실패 처리한다.
날짜가 바뀌는 중에 받은 응답은 503으로 폐기한다. 클라이언트가 새로고침하면 새 날짜로 다시 조회한다.
제출 기록의 UNKNOWN과 증권사 조회 행의 UNCONFIRMED는 서로 독립적이다.
