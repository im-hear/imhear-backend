# 종목 현재가 SSE (#18)

선행: #16 조회 API, #17 현재가 Consumer, DATA #33. 기본 비활성.
시세 조회 전용 공개 API이며 사용자 거래/개인 알림 SSE가 아니다. FE 화면 연결은 후속 작업이다.

## HTTP와 이벤트 계약

`GET /api/v1/quotes/{symbol}/stream` — 6자리 종목 코드, 한 연결에 한 종목.
`Content-Type: text/event-stream`, `Cache-Control: no-store`, `X-Accel-Buffering: no`.

첫 데이터는 `snapshot`, 이후 증가하는 `orderKey`의 `quote.updated`다. 두 data 형식은 같다.
아래는 **replay 예시**이며 실제 현재 가격이 아니다.

```text
id: 202612070000010000000000000000000103
event: snapshot
data: {"schemaVersion":1,"dataset":"replay-kiwoom-quote-example","symbol":"005930","price":"70000","currency":"KRW","asOf":"2026-12-07T00:00:01Z","receivedAt":"2026-12-07T00:00:02Z","sourceEventId":"40ae839bef109deb231c29f46e51991ebcd50384ac9128786a1b36d3334d7076","orderKey":"202612070000010000000000000000000103","source":"kiwoom-ticks","status":"sample","sample":true,"maxAgeSeconds":30,"coverage":"unknown"}

: heartbeat

```

- price는 정수 원화 문자열. asOf는 원천 체결 시각, receivedAt은 DATA 수신 시각이다.
- sourceEventId는 원천 Tick ID. DATA envelope eventId와 다르다. 스트림은 envelope eventId를 제공하지 않는다.
- SSE id는 orderKey(36자리 문자열). 같은 dataset/symbol 안에서 문자열로 비교한다. 숫자로 변환하지 않는다.
- source=`kiwoom-ticks`, coverage=`unknown`. status는 기존 API와 같은 fresh/stale/future/sample.
- 상태는 서버 평가 시점 기준이다. FE는 새 이벤트가 없어도 asOf/maxAgeSeconds로 표시 지연을 갱신해야 한다.
  heartbeat는 연결 생존만 뜻하며 시세 최신성을 증명하지 않는다.
- REST 보완 시세는 원천 체결 시각/정렬 키가 없으므로 SSE 초기화에 사용하지 않는다.
  기존 GET 현재가 API로 unverified 응답을 조회할 수 있다.

## 초기 동기화와 재연결

1. 구독을 등록하고 bounded queue에 이벤트를 받기 시작한다.
2. #16 `MarketService.snapshot`으로 DATA MySQL을 읽는다. Redis는 읽지 않는다.
3. snapshot을 첫 프레임으로 넣고, 버퍼에서 snapshot보다 새로운 이벤트만 보낸다.
4. 이후 동일/작은 orderKey는 제외한다. 동일 orderKey에 가격/원천 ID 등이 다르면 연결을 종료한다.

DATA DB가 BE Consumer보다 앞서 있어도 오래된 Outbox 이벤트가 snapshot을 덮지 않는다.
스냅샷 조회 중 받은 새로운 이벤트는 버퍼를 통해 이어진다. 버퍼 상한을 넘으면 조용히 유실시키지 않고
연결을 거절/종료하여 새 snapshot으로 복구한다.

`Last-Event-ID`는 재생 커서로 사용하지 않는다. 재연결마다 새로운 DB snapshot을 보낸다.
FE는 재연결 사이에도 마지막 orderKey를 유지하여 같은/과거 데이터를 무시한다. dataset이나 종목을
바꾸면 그 비교 상태도 분리한다. 모든 중간 체결의 전달·브라우저 수신 확인을 보장하는 API가 아니다.
연결이 끊긴 동안의 차트는 bars API로 별도 조회한다.

## 오류

시작 전: `application/problem+json`의 status/detail/instance/code/traceId/retryable.
기존 현재가/분봉 API의 `{code,message}` 계약은 바꾸지 않는다.

| HTTP | code | 조치 |
| --- | --- | --- |
| 400 | INVALID_MARKET_QUERY | 종목 코드 수정 |
| 404 | QUOTE_NOT_FOUND | DATA 수집 확인, 추후 다시 조회 |
| 429 | STREAM_CAPACITY | 연결 상한 또는 worker 포화. 지수 backoff 후 제한 재시도 |
| 503 | STREAM_DISABLED | 실행 설정 확인 |
| 503 | MARKET_UNAVAILABLE / STREAM_UNAVAILABLE | 저장소/dispatcher 확인 후 재시도 |
| 503 | STREAM_SNAPSHOT_UNORDERED | tick snapshot을 기다리며 기존 REST API로 표시 |
| 503 | STREAM_OVERFLOW / STREAM_ORDER_CONFLICT / STREAM_CLOSED | 새 snapshot으로 제한 재연결 |
| 500 | INTERNAL_ERROR | traceId와 서버 상태 확인 |

스트림 시작 후에는 가능한 경우 다음 이벤트를 쓰고 닫는다. 이미 끊어졌거나 느린 socket에는 오류 프레임도
도달하지 않을 수 있으므로 EOF/네트워크 오류도 복구 신호다. 내부 SQL/자격 증명/예외 원문은 공개하지 않는다.

```text
event: stream.error
data: {"code":"STREAM_UNAVAILABLE","message":"최신 시세로 다시 연결해 주세요.","traceId":"opaque-id","retryable":true}

```

STREAM_OVERFLOW(큐 초과), STREAM_SLOW_CLIENT(쓰기 지연), STREAM_ORDER_CONFLICT,
STREAM_RECONNECT(연결 수명 종료), STREAM_UNAVAILABLE(전달 저장소 장애)이 종료 사유다.

## 지원 배포 구성

```text
DATA -> Kafka derived topic -> BE Consumers (같은 group, 같은 BE 이벤트 DB)
                                -> latest/seen/delivery_outbox 원자 저장
DATA MySQL snapshot -----------------------------+
                                                 v
                          단일 SSE gateway (Outbox poll -> local subscribers)
                                                 |
                                           FE EventSource
```

- **동일 BE 이벤트 schema당 SSE gateway 1개**. gateway에는 #17 Consumer와 DATA 조회 연결을 설정한다.
  같은 schema는 한 dataset 전용으로 사용한다. 다른 dataset은 별도 schema/group으로 배치한다.
- 다른 BE 인스턴스의 `QUOTE_STREAM_ENABLED=false`. Consumer는 동일 group/DB를 공유할 수 있다.
  `/api/v1/quotes/*/stream`은 반드시 gateway에 라우팅한다. 일반 API를 별도 replica로 분산하는 것은 가능하다.
- gateway가 MySQL 세션 advisory lock을 보유한다. 동일 schema에 두 번째 gateway를 켜면 기동 실패한다.
  lock을 확인할 수 없으면 기존 스트림을 닫고 새 연결을 거절한다. lock 유실 후에는 앱을 재시작한다.
- 순환 배포는 기존 gateway 종료 후 새 gateway 시작(Recreate)으로 한다. 이 사이 FE는 재연결한다.
- 인스턴스마다 Kafka group만 달리하여 SSE를 분산하면 공유 seen/outbox가 fanout을 보장하지 않는다.
  다중 gateway는 별도 broadcast/복구 설계가 필요하며 이번 지원 범위가 아니다.
- 200ms fixed delay마다 미완료 Outbox 최대100개를 조회한다. 순서 커서 `id > lastId`는 쓰지 않는다.
  트랜잭션 커밋 순서가 auto-increment ID 순서와 다를 수 있기 때문이다.
- 각 row를 구독 큐에 전달한 뒤 잠금을 소유한 DB 세션에서 정확한 id의 delivered_at을 기록한다.
  UPDATE 조건에서도 현재 세션의 lock 소유권을 검사하므로 이전 gateway가 잠금 유실 후 행을 완료할 수 없다. 브라우저 수신 완료를 의미하지 않는다.
  구독자가 없는 이벤트도 완료 처리하며 신규 연결은 DB snapshot을 읽는다. ACK 실패 시 재조회/중복이 가능하다.
- Outbox/seen 보존·정리 정책은 #17과 동일하게 아직 자동화되지 않았다. 장기간 부하 운영 전 보관/정리 기준을 정한다.

## 설정과 자원 상한

#17 설정에 아래를 추가한다. Spring Boot는 `.env`를 자동으로 로드하지 않으므로 셸에 export한다.

```sh
export QUOTE_STREAM_ENABLED=true
export QUOTE_STREAM_DEPLOYMENT=single-gateway
export QUOTE_STREAM_MAX_CONNECTIONS=128
export QUOTE_STREAM_BUFFER_SIZE=128
export QUOTE_STREAM_HEARTBEAT_MILLIS=15000
export QUOTE_STREAM_LIFETIME_MILLIS=300000
export QUOTE_STREAM_WRITE_TIMEOUT_MILLIS=10000
```

- 연결 상한1..256, 큐2..1024, heartbeat100..30000ms, 수명1000..900000ms, 쓰기 timeout100..30000ms.
- 최대 worker 수=연결 상한, 실행기 대기 큐0. 쓰기가 막힌 연결은 구독에서 제거하고,
  실제 writer가 끝날 때까지 admission slot을 보유한다. 대체 연결을 무한히 만들어 thread가 늘지 않는다.
- 쓰기 watchdog은 100ms마다 확인한다. 소켓 쓰기 강제 중단을 보장하지 않는다. servlet async timeout은 수명+1초다.
  프록시/컨테이너 write timeout도 설정해야 한다. 느린 연결이 상한을 모두 차지하면 새 연결은 거절된다.
- MVC async 실행기를 이 기능이 설정한다. 이후 다른 장기 async API 추가 시 실행기 공유를 다시 검토한다.
- 프록시 buffering을 끄고 read timeout을 heartbeat보다 크게 설정한다. SSE 경로 압축/중간 캐시도 확인한다.
  단일 gateway와 MySQL advisory lock을 지원하는 배포에서 검증해야 한다.

## FE 예시

같은 origin(또는 기존 FE 개발 proxy) 기준이다. 별도 임의 CORS 허용을 추가하지 않는다.
아래는 연결/복구의 최소 예시다. 실제 FE에서는 기존 시세 schema 검증, 접근성 안내, stale 타이머를 함께 적용한다.

```js
function watchQuote(symbol, dataset, renderQuote, reportState) {
  let source, timer, stopped = false, attempts = 0, lastOrder = '';
  function reconnect() {
    source?.close();
    clearTimeout(timer);
    if (stopped) return;
    if (++attempts > 5) { reportState('다시 연결 버튼을 눌러 주세요.'); return; }
    reportState('시세 연결 복구 중');
    timer = setTimeout(connect, Math.min(30000, 1000 * 2 ** (attempts - 1)) + Math.random() * 500);
  }
  function accept(event) {
    try {
      const q = JSON.parse(event.data);
      if (q.schemaVersion !== 1 || q.dataset !== dataset || q.symbol !== symbol ||
          typeof q.orderKey !== 'string' || !/^\d{36}$/.test(q.orderKey) ||
          typeof q.price !== 'string' || !/^[1-9]\d{0,11}$/.test(q.price)) throw new Error('invalid quote');
      attempts = 0;
      reportState('연결됨'); // 연결 상태와 q.status(시세 상태)는 다르다.
      if (q.orderKey <= lastOrder) return;
      lastOrder = q.orderKey;
      renderQuote(q);
    } catch { reconnect(); }
  }
  function connect() {
    if (stopped) return;
    source = new EventSource(`/api/v1/quotes/${encodeURIComponent(symbol)}/stream`);
    source.addEventListener('snapshot', accept);
    source.addEventListener('quote.updated', accept);
    source.addEventListener('stream.error', reconnect);
    source.onerror = reconnect;
  }
  connect();
  return () => { stopped = true; clearTimeout(timer); source?.close(); };
}
```

화면 이탈/종목 변경 때 반환 함수를 실행한다. EventSource는 시작 전 HTTP 오류 body를 직접 보여주지 않으므로
설정 오류 진단은 curl/Network 탭으로 확인한다. 원천 ID, 통화, 시각 등 전체 DTO 검증은 FE 계약 테스트에 포함한다.

## 로컬 검증

1. [#17 실행 절차](quote-event-consumer.md)에 따라 DATA의 mysql/redis/kafka, 수집·processing·outbox를 실행한다.
2. BE DATA 조회 설정(MARKET_DATASET 등)과 #17의 별도 BE 이벤트 schema/group 설정을 맞춘다.
3. 위 QUOTE_STREAM_ENABLED를 켜고 `./mvnw spring-boot:run`으로 BE를 시작한다.
4. 다른 터미널에서 실행한다. 이 창은 연결을 계속 유지한다.

```sh
curl -N -i http://localhost:8080/api/v1/quotes/005930/stream
```

snapshot을 먼저 받고 새 시세 때 quote.updated를 받는지 확인한다. 새 시세가 없으면 heartbeat만 오는 것이 정상이다.
Ctrl+C 후 재실행하면 새로운 DB snapshot으로 시작한다. REST 시세만 있으면 503 STREAM_SNAPSHOT_UNORDERED다.
실제 키움 검증은 데이터가 도착하는 시간/환경에서 별도로 수행한다.

```sh
# 단위·HTTP 계약·형식·패키징
./mvnw -B -ntp verify
# 기존 로컬 MySQL/Redis/Kafka fixture가 준비된 환경에서 전체 검증
PIPELINE_INTEGRATION=true ./mvnw -B -ntp -Dmarket.benchmark=true verify
```

관측: `market.quote.stream.connections`, `admitted`, `available`, `dispatched`,
`dispatch.failures`, `dispatch.duration`, `closed{reason}`. 기존 consumer lag와 DATA asOf 지연도 함께 확인한다.
기본 actuator는 health만 공개한다. 운영 metrics 수집 노출/인가 설정은 별도로 적용한다.

## #17 squash merge 이후

현재 PR의 base는 #17 브랜치로 두면 #18 변경만 리뷰할 수 있다.
#17이 develop에 squash merge되면 깨끗한 작업 트리에서 다음처럼 #18 커밋만 옮긴다.

```sh
git fetch origin
git switch 'feat/#18-quote-sse'
git branch 'backup/#18-before-rebase'
git rebase --onto origin/develop 'base/#18-from-17' 'feat/#18-quote-sse'
git log --oneline origin/develop..HEAD
git diff --stat origin/develop...HEAD
```

충돌을 해결하고 verify를 다시 실행한 뒤 PR base를 develop으로 바꾼다. 이미 원격에 올린 개인 브랜치는
팀과 공유 여부를 확인하고 `git push --force-with-lease`로 갱신한다. 기준 브랜치는 정리 완료까지 보존한다.

## 공식 근거

[Spring MVC async](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-ann-async.html),
[Spring 7 ServletServerHttpResponse flush](https://docs.spring.io/spring-framework/docs/current/javadoc-api/org/springframework/http/server/ServletServerHttpResponse.html).
