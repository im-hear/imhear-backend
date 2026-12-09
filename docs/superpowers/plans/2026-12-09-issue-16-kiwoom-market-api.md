# BE #16 키움 조회 API 구현 계획

사용자가 등록한 #16과 이번 구현 지시를 기준으로 실행한다. 기존 JdbcTemplate 읽기 어댑터와 HTTP 계약을 확장하고 새 의존성은 추가하지 않는다.

## 계약과 설계

- 기존 GET /api/v1/quotes/{symbol}, /bars/{symbol} 유지. KIS 기본 설정도 유지한다.
- DATA의 dataset 분류 규칙으로 KIS/키움 출처를 선택하며 다른 제공자 payload는 거부한다.
- quote에 sourceEventId와 orderKey를 추가한다. 기존 eventId는 원천 ID 의미를 유지한다. quote.updated envelope ID와 다르다.
- 키움 Tick 순서는 UTC 마이크로초 20자리 + 누적량 16자리. 키움은 누적량 필수, KIS 레거시 누적량 누락은 null로 호환한다. REST는 두 필드 null이며 수신 시각을 체결 시각으로 만들지 않는다.
- GET /api/v1/quotes/{symbol}/snapshot은 DB만 조회한다. 기존 persistedQuote의 선택적 REST fallback을 재사용하되 REST에는 순서가 없음을 명시한다. DB 장애 시 Redis로 대체하지 않는다.
- 오류는 기존 code/message 및 400/404/503을 유지한다. 공통 Problem Details 이전, Kafka/SSE, FE는 후속 이슈다.
- REST 분봉 version은 DATA가 생성한 양의 long 범위 정수이며 단조 증가 번호가 아니다. 거래량 0을 허용한다.

## 실행 순서

- [x] DATA 생성 픽스처와 MVC 테스트로 잘못된 출처·미구현 스냅샷·누적량 누락 실패 확인.
- [x] MarketSettings/MarketService/MarketData/MarketController 확장 및 기존 KIS 테스트 통과.
- [x] live 키움 REST·지연·오류·정밀도 경계 테스트 추가 및 통과.
- [x] DB/Redis 통합 검증: 격리 replay 데이터로 캐시보다 새 DB를 스냅샷이 반환하는지 확인.
- [x] Swagger·환경 예제·API 계약과 성능 측정 결과 문서화, Maven verify 후 커밋.

## 성능 검증

기존 KIS 조회/봉 집계의 서비스 처리 시간을 같은 입력으로 전후 비교한다. 외부 I/O를 제외한 한계를 기록한다. 새 snapshot은 DB 1회(REST fallback이면 최대 2회), Redis 0회가 설계 목표다. 실제 DB 환경이 가능하면 실행계획 및 통합 요청 지연도 기록한다. 기존 배포 성능 예산은 없으며 로컬 수치를 운영 보장으로 표현하지 않는다.

검증 기록: [BE #16 구현·검증 기록](../../issue-16-verification.md). 구현 방식은 기존 읽기 어댑터 확장을 유지했고 후속 스트림 로직은 추가하지 않았다.
