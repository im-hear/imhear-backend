# 회원별 키움 모의계좌 조회 (#42)

기본적으로 연결 파일이 없으면 기능은 꺼져 있다. [패스키 모의주문](paper-orders.md)은 별도 활성화한다. 실거래 서버, 공유 계좌 자동 배정, 회원별 가상 잔고 생성은 지원하지 않는다.
서로 독립된 잔고를 제공하려면 회원마다 **다른 키움 모의계좌와 그 계좌 전용 앱 키**가 필요하다.

## 연결 절차

1. 기존 [회원 인증](passkey-auth.md)을 활성화하고 가입한 회원이 로그인해 패스키를 등록한다.
2. 관리자는 소유 관계를 확인하고 해당 환경의 `GET /api/v1/members/me` 응답에서 `id`를 확인한다. 이메일 앞부분·닉네임·증권사 로그인 ID로 추측하지 않는다.
3. 저장소·Docker 빌드 컨텍스트 밖에 서버 프로세스만 읽는 JSON 파일을 만든다. 아래 예시를 교체한다. 계좌 ID는 새 UUID로 발급하고 회원 ID와 구분한다.

```json
[
  {
    "memberId": "11111111-1111-4111-8111-111111111111",
    "accountId": "22222222-2222-4222-8222-222222222222",
    "accountNumber": "<키움 모의계좌 10자리 숫자>",
    "appKey": "<모의투자 앱 키>",
    "secretKey": "<모의투자 시크릿>"
  }
]
```

4. 서버에 `KIWOOM_ACCOUNTS_FILE`로 해당 파일의 절대 경로를 지정한 뒤 재시작한다. Docker에서는 읽기 전용 마운트와 컨테이너 안의 경로가 필요하다. 로컬 PowerShell 예시는 다음과 같다.

```powershell
$env:KIWOOM_ACCOUNTS_FILE = 'C:\private\imhear\accounts.json'
.\tools\member-local.ps1 Run -Mailpit
```

파일은 최대 64 KiB의 비어 있지 않은 배열이다. 각 객체는 위 다섯 문자열만 허용한다. 소문자 UUID, 계좌번호, 앱 키가 중복되거나 항목이 잘못되면 시작하지 않는다.
권한을 철회하거나 키를 교체할 때도 파일 수정 후 재시작한다. 회원이 하나도 없으면 환경변수를 제거한다.
설정 파일은 서버만 관리하고 프런트·Git·이미지·로그에 포함하지 않는다. 개발 서버의 기존 8자리 번호를 임의로 채우지 않는다.

## 읽기 API

기존 회원 Bearer 토큰을 사용한다. Spring 직접 호출 기준이며 별도 프록시에서는 아래 GET 경로 전달과 캐시 금지가 필요하다.

| 경로 | 성공 결과 |
| --- | --- |
| `/api/v1/accounts` | 연결된 계좌의 `accountId`, `environment=paper`, `source=kiwoom-rest`, `currency=KRW` 배열. 미연결 회원은 빈 배열 |
| `/api/v1/accounts/{accountId}/balance` | `account`, `fetchedAt`, `balance.cashBalance`(예수금), `balance.totalEvaluation`(자산평가금액) |
| `/api/v1/accounts/{accountId}/holdings` | `account`, `fetchedAt`, `holdings` 배열. 빈 계좌는 빈 배열 |

보유 종목은 종목코드·이름(`symbol`, `name`), 보유·매매가능 수량(`quantity`, `orderableQuantity`, 주),
평균매입가·현재가·평가금액·평가손익(`averagePurchasePrice`, `currentPrice`, `evaluationAmount`, `profitLoss`, 원),
수익률(`profitLossRate`, %)을 담는다. 숫자는 소수 문자열이며 현재가의 방향 부호만 제거한다.
`fetchedAt`은 Spring의 조회 완료 UTC 시각이다. 두 API와 각 TR의 조회 시점은 다를 수 있다. 예수금을 주문 가능 금액으로 사용하지 않는다.

각 요청에서 소유자 확인 후 키움 모의 서버의 ka00001 계좌번호 전체를 대조한다. 예수금은 kt00001, 자산평가금액은 kt00004,
보유 종목은 [kt00018](https://openapi.kiwoom.com/m/guide/apiguide/08/kt00018) KRX 합산 기준이다.
계좌별 토큰과 호출 간격은 단일 Spring 프로세스 안에서 관리한다. 여러 인스턴스나 데이터 수집기와 키를 공유하면 한도 조정이 별도로 필요하다.
동일 계좌는 직렬로 요청한다. 락 대기 최대 4초, 조회 28초, 호출별 5초, 연속 조회 최대 20페이지다.

## 실패와 검증

- 인증 누락은 401, 패스키 미등록은 403이다. 로그인 회원과 요청 계좌가 다르거나 존재하지 않으면 동일한 404 `PAPER_ACCOUNT_NOT_FOUND`를 반환한다.
- 기능 미설정은 503 `PAPER_ACCOUNT_DISABLED`, 증권사 오류·시간 초과는 503 `PAPER_ACCOUNT_PROVIDER_UNAVAILABLE`이다. 후자만 잠시 뒤 다시 조회한다.
- 계좌 불일치는 502 `PAPER_ACCOUNT_MISMATCH`, 응답·연속 조회 이상은 502 `PAPER_ACCOUNT_INVALID_RESPONSE`다. 설정과 원천을 확인한다. 부분 결과나 임의의 0원을 반환하지 않는다.
- `./mvnw verify`는 합성 HTTP 서버, 서비스 권한, MockMvc 보안 필터를 검사한다. 별도 모의 서버 검사는 전용 프로세스에 `IMHEAR_PAPER_READ_TEST=true`, `KIWOOM_APP_KEY`, `KIWOOM_APP_SECRET`, `KIWOOM_ACCOUNT_NUMBER`를 주입하고 `./mvnw -Dtest=KiwoomPaperIntegrationTests test`로 실행한다. 이 검사는 테스트 회원을 사용하고 고객 데이터나 연결 파일을 저장하지 않는다.
