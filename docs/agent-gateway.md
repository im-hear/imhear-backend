# 에이전트 질문 게이트웨이

프런트의 회원 채팅 요청은 Spring의 `POST /api/v1/agent/questions`로 보낸다.
기존 회원 액세스 토큰과 CSRF 검증이 적용된다.
요청 본문은 질문 `query`와 선택 필드 `symbol`로 구성한다.

Spring은 내부 FastAPI의 `POST /internal/v1/questions`에 질문과 종목만 전달한다.
두 서비스에 동일한 별도 비밀값 `AGENT_INTERNAL_TOKEN`을 설정하고,
Spring의 `AGENT_INTERNAL_BASE_URL`에는 내부 서비스 origin을 지정한다.
FastAPI는 외부 프록시에서 공개하지 않는다.

FastAPI 결과는 분석과 주문 화면 이동에 사용한다. 계좌 조회, 초안 생성,
패스키 승인, 주문 제출은 기존 Spring API에서 처리한다.
게이트웨이는 외부 오류 본문을 그대로 전달하지 않고 `AGENT_UNAVAILABLE`로 응답한다.
