# 현재가 Kafka Consumer (#17)

선행: BE #16. 생산자: DATA #33 `docs/quote-events.md`.
이 모듈은 종목 상세용 시장 시세를 소비한다. 사용자 주문·계좌 체결이 아니다.
기존 `/quotes`, `/bars`, `/snapshot`은 DATA 조회 계약을 유지한다.

## 처리 흐름과 책임

```text
imhear.{dataset}.derived.v1 (Kafka key=6자리 종목코드)
  → 크기/UTF-8/중복 JSON 키/필드·이벤트 ID·원천 순서 검증
  → BE MySQL transaction: latest + seen + delivery_outbox 또는 quarantine
  → DB commit 완료
  → Kafka offset sync commit
```

새 Consumer는 기본 비활성이다. market.pipeline.dataset을 재사용하되 키움 데이터셋만 허용한다.
`live-kiwoom-paper`/`live-kiwoom-real` 또는 opt-in한 `replay-kiwoom-*`만 사용한다.
토픽은 dataset으로 유도하며 wildcard 구독은 하지 않는다. DATA 가공 그룹과 다른 BE 전용 group을 사용한다.
새 group은 earliest, 기존 group은 committed offset에서 시작한다. reset으로 이전 처리 위치를 임의 변경하지 않는다.

Spring Kafka RECORD ack, enable.auto.commit=false, syncCommits=true, max.poll.records=1.
DB 저장 실패 시 1초 backoff로 계속 재시도한다. 해당 파티션은 진행을 멈추고 offset을 건너뛰지 않는다.
운영자가 DB·마이그레이션·연결 설정을 복구하거나 소비를 정지해야 한다. 무한 재시도는 자동 복구 보장이 아니다.

## 이벤트 계약

DATA 예시를 `src/test/resources/market/quote-updated.json`에 복사해 계약 테스트한다.
버전은 JSON 정수 1, 가격은 1~999999999999의 정수 문자열, market=KRX, currency=KRW,
source=kiwoom-ticks, coverage=unknown이며 replay 여부와 sample이 일치해야 한다.
`asOf`/`receivedAt`은 offset 포함 시각(마이크로초 정밀도)이다. 원천 시각을 현재 시각으로 변경하지 않는다.
orderKey는 asOf의 UTC 20자리와 양수 누적량(최대 10^15) 16자리를 검증하고 문자열로 비교한다.
파생 eventId는 SHA-256(dataset:symbol:quote.updated:sourceEventId)와 일치해야 한다.
원천 sourceEventId 자체의 생산자 원문은 이 모듈이 가지고 있지 않으므로 재계산하지 않는다.

중복 비교는 JSON 객체 필드 정렬·공백 제거 후 **전체 payload** SHA-256이다.
추가 필드는 허용하지만 같은 ID에서 내용이 바뀌면(추가 필드 포함) 충돌이다.
소수 JSON 값은 BigDecimal로 읽어 미세한 값 차이도 fingerprint에 보존한다.
문자열 시각의 표현 차이도 payload 변경이며 ID를 유지한 재발행은 원본 payload를 유지해야 한다.

| 상황 | 결과 |
| --- | --- |
| 새로운 ID + 큰 orderKey | APPLIED, latest·seen·outbox 같은 트랜잭션 |
| 같은 ID + 같은 fingerprint | DUPLICATE, 새 outbox 없음 |
| 같은 ID + 다른 fingerprint | EVENT_ID_COLLISION 격리 |
| 새로운 ID + 작은 orderKey | STALE, seen만 기록 |
| 같은 orderKey + 다른 sourceEventId 또는 내용 | ORDER_KEY_COLLISION 격리 및 해당 ID/fingerprint 예약 |
| bar.updated / price.alert | DEFERRED_BAR / DEFERRED_ALERT로 보관. 시세로 적용하지 않음 |
| 미지원 버전/타입, 잘못된 key/필드/JSON | 원인 코드와 위치를 격리 |

알려진 다른 타입은 공통 envelope까지만 검증한다. 그 타입의 업무 처리 성공을 의미하지 않는다.
종목별 행 생성/upsert 및 FOR UPDATE 잠금으로 동시 최초 처리와 순서 비교를 직렬화한다.
DB commit 후 offset commit 전 종료되면 재전달되지만 seen으로 중복 적용을 억제한다.
순서 충돌로 격리한 ID도 seen에 보존한다. 같은 내용 재전달은 계속 격리하고, 같은 ID의 수정된 payload는 ID 충돌로 거부한다.

## 영구 상태와 SSE 연결 경계

별도 BE schema의 Flyway history `be_quote_schema_history`, migration `db/quote-events`를 사용한다.
DATA schema를 이 연결에 지정하지 않는다. 빈 전용 schema에서 초기화하며 자동 baseline/clean을 사용하지 않는다.

| 테이블 | 의미 |
| --- | --- |
| be_quote_latest | dataset·symbol별 이 Consumer가 확인한 최신 이벤트 |
| be_quote_seen | 파생 eventId별 fingerprint 및 최초 처리 결과 |
| be_quote_delivery_outbox | 실제 최신 순서가 전진한 이벤트의 발행 대기 |
| be_quote_quarantine | topic·partition·offset별 미지원/충돌/잘못된 메시지 보관 |

`QuoteEventStore.latest(dataset,symbol)`과 `pendingChanges(limit)`가 후속 SSE의 읽기 경계다.
DB consumer 상태는 Kafka lag가 있으면 DATA의 `/snapshot`보다 오래될 수 있다.
후속 SSE는 #16 DB 스냅샷과 이벤트를 orderKey로 비교해야 한다.
Outbox의 읽기·전송 완료 marking·재전송·다중 인스턴스 fan-out은 다음 이슈에서 구현한다.
현재 outbox 조회만으로 전달 완료를 표시하지 않는다. auto-increment ID는 commit 순서가 아니므로
단순 `id > lastCursor` 소비로 미커밋 행을 건너뛰지 않는다. SSE exactly-once를 보장하지 않는다.

## 격리 확인·재처리 기준

```sql
SELECT topic, partition_id, record_offset, reason, original_size,
       OCTET_LENGTH(value_bytes) AS retained_bytes, value_sha256, created_at
FROM be_quote_quarantine ORDER BY created_at DESC LIMIT 50;
SELECT dataset, symbol, order_key, updated_at FROM be_quote_latest;
SELECT id, dataset, symbol, event_id FROM be_quote_delivery_outbox
WHERE delivered_at IS NULL ORDER BY id LIMIT 50;
```

- 일반 로그에는 payload·SQL·자격 증명을 출력하지 않는다. DB 격리 원문은 제한된 운영자만 조회한다.
- 메시지는 최대 1MiB까지 검증하며 격리 원문은 value 64KiB/key 256 bytes로 제한한다.
  original_size/해시/원래 Kafka 좌표를 함께 보존한다. 원문이 잘렸으면 보존 기간 내 Kafka에서 회수해야 한다.
- 원인을 먼저 고친 뒤 원본 전체 bytes와 해시를 확인하고 **동일 dataset/topic/key로 선택한 한 건만 재발행**한다.
  원본 payload가 정상인 일시 장애는 Consumer 재시도로 복구하며 수동 재발행할 필요가 없다.
- 미지원 타입/버전은 지원 코드를 배포한 뒤 재처리한다. DEFERRED 타입의 실제 처리기는 별도 Consumer Group을 사용하거나 보관분을 명시적으로 이전한다.
- ID/순서 충돌은 생산자와 원천을 확인한다. seen/latest를 삭제하거나 orderKey를 임의로 키워 통과시키지 않는다.
  원천 정정 계약이 필요한 충돌은 자동 재처리하지 않는다.
- 이 PR은 관리자 재발행 API/UI를 제공하지 않는다. 재발행 결과는 새 Kafka 좌표로 남고 기존 격리 행은 감사 기록으로 유지한다.
- seen/latest/outbox/quarantine 자동 삭제는 없다. Kafka 보존 기간과 운영 복구 범위를 합의하기 전 prune하지 않는다.
  특히 seen을 삭제하면 과거 충돌 판별 근거가 사라진다. outbox 소비 전까지 저장량이 증가한다.

## 실행

로컬 Compose MySQL·Kafka가 실행 중이고 DATA가 derived.v1 토픽을 생성한 상태여야 한다.
로컬 전용 schema/계정 준비(BE 폴더):

```sh
docker compose -f ../DATA/compose.pipeline.yaml exec -T mysql \
  mysql -uroot -plocal-root-only < tools/setup-quote-events-local.sql
```

BE 터미널에서 기존 조회용 MARKET_* 설정에 다음을 추가한다. BE는 .env를 자동 로드하지 않는다.

```sh
export MARKET_DATASET=live-kiwoom-paper
export MARKET_ALLOW_REPLAY=false
export QUOTE_EVENTS_ENABLED=true
export KAFKA_BOOTSTRAP_SERVERS=127.0.0.1:19092
export QUOTE_EVENTS_GROUP_ID=imhear-be-quotes-paper-v1
export QUOTE_EVENTS_DB_URL='jdbc:mysql://127.0.0.1:13306/imhear_be_events?connectionTimeZone=UTC&connectTimeout=2000&socketTimeout=3000'
export QUOTE_EVENTS_DB_USER=be_quote_consumer
export QUOTE_EVENTS_DB_PASSWORD=local-quote-events-only
./mvnw spring-boot:run
```

표시한 암호는 로컬 전용 예제이며 운영에는 별도 제한 계정/secret 주입을 사용한다.
읽기 전용 MARKET_DB_*와 쓰기 가능한 QUOTE_EVENTS_DB_*를 분리한다.
이번 연결 검증은 로컬 PLAINTEXT Kafka 기준이며 운영 SASL/TLS 구성은 별도 배포 작업이다.
변경 적용은 BE state schema/consumer → DATA 이벤트 계약 호환 확인 → 후속 SSE 순서다.
롤백은 consumer를 끄고 테이블/offset을 유지한다. 스키마나 Kafka topic을 삭제·재생성하지 않는다.

## 관측과 검증

`market.quote.events{result=APPLIED|DUPLICATE|STALE|QUARANTINED|DEFERRED_BAR|DEFERRED_ALERT|FAILED}` 카운터와
`market.quote.events.duration` 타이머를 등록한다. topic·symbol·eventId를 지표 라벨로 넣지 않는다.
Actuator 외부 metrics 공개 범위는 변경하지 않았다. Consumer lag는 Kafka group 도구로 확인한다.
장중 무거래와 수신 단절은 이벤트가 없다는 사실만으로 구별할 수 없다.

```sh
PIPELINE_INTEGRATION=true ./mvnw -B -ntp verify
```

통합 테스트는 로컬 Compose root 테스트 계정으로 고유 `be17_*` schema와 `replay-kiwoom-kafka-*` topic을 생성하고 자신이 만든 자원만 삭제한다.
기존 #16 통합 픽스처는 `tools/seed-kiwoom-api-check.py`로 준비한다. 실제 키움 접속이나 주문은 하지 않는다.

## 종목 SSE 후속 작업 (#18)

#18 브랜치에서는 delivery_outbox를 단일 gateway가 읽어 종목별 SSE로 전달한다.
설정·배포 제약·delivered_at 의미는 [SSE 계약](quote-sse.md)을 따른다.
위 #17 당시의 미구현 설명과 #18 도입 상태를 구분한다.
