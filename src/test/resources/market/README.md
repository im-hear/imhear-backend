# DATA 계약 픽스처

2026-12-09 DATA의 `Tick.wire()`와 `kiwoom_snapshot.normalize()`로 생성한 합성 데이터다.
실제 계좌·토큰·키움 실수신 원문은 포함하지 않는다.

- `kiwoom-tick.json`: DATA `docs/examples/quote-updated.json`과 같은 원천 ID·체결 시각·누적량.
  `eventTime=2026-12-07T00:00:01Z`, `cumulativeVolume=103` →
  `orderKey=202612070000010000000000000000000103`.
- `kiwoom-rest-quote.json`, `kiwoom-rest-bars.json`: `normalize('paper', '005930', ...)` 결과.
  현재가 `cur_prc=-70000`, 분봉 `cntr_tm=20261207090000`, OHLC=70000,
  `trde_qty=0`, 수신 시각 `2026-12-07T00:00:02Z`.
  가격 부호는 DATA가 정규화하며 BE에서 다시 제공자 원문을 해석하지 않는다.
- 통합 검증의 실제 MySQL/Redis 입력은 `tools/seed-kiwoom-api-check.py`에서 DATA 함수로 생성한다.
