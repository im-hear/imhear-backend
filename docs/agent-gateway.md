# 에이전트 질문 게이트웨이

프런트의 회원 채팅 요청은 Spring의 `POST /api/v1/agent/questions`로 보낸다.
기존 회원 액세스 토큰과 CSRF 검증이 적용된다.
요청 본문은 질문 `query`와 선택 필드 `symbol`, `history`로 구성한다.
대화 기록은 `role`과 `content`만 담은 배열로 최대 8개까지 보낼 수 있다.
역할은 `user` 또는 `assistant`이고, 문구는 비어 있지 않은 문자열이며 최대 500 UTF-16 코드 단위다.

Spring은 내부 FastAPI의 `POST /internal/v1/questions`에 질문과 요청에 포함된 종목·대화 기록만 전달한다.
두 서비스에 동일한 별도 비밀값 `AGENT_INTERNAL_TOKEN`을 설정하고,
Spring의 `AGENT_INTERNAL_BASE_URL`에는 내부 서비스 origin을 지정한다.
FastAPI는 외부 프록시에서 공개하지 않는다.

FastAPI 결과는 분석과 주문 화면 이동에 사용한다. 계좌 조회, 초안 생성,
패스키 승인, 주문 제출은 기존 Spring API에서 처리한다.
게이트웨이는 외부 오류 본문을 그대로 전달하지 않고 `AGENT_UNAVAILABLE`로 응답한다.

화면 이동은 `route.intent=NAVIGATE`와 열거형 `route.destination`으로 전달한다.
`HOME`, `SEARCH`, `WATCHLIST`, `STOCK`, `ASSETS`, `ORDERS`, `NEWS`,
`DISCLOSURES`, `NOTIFICATIONS`, `PROFILE`, `SETTINGS`, `SECURITY`, `LOGIN`,
`SIGNUP`, `RECOVER`만 지원한다. `STOCK`은 6자리 `symbol`이 필수이고,
`NEWS`와 `DISCLOSURES`는 선택이다. 다른 목적지에는 종목을 전달하지 않는다.
브라우저는 목적지를 앱의 고정 경로에 연결한다. 공급자가 보낸 URL이나 경로 문자열은 전달하지 않는다.

서비스 이용 안내는 `route.intent=GUIDE`와 `route.message`로 전달한다.
문구는 비어 있을 수 없으며 1,000 UTF-16 코드 단위를 넘을 수 없다.
`symbol`과 `destination`은 생략하거나 `null`이어야 한다. 안내 응답에서는 의도와 문구만 공개한다.

NEWS, ANALYSIS, DECISION 응답은 동일 실행·종목의 news가 필요하다. SUCCESS는
result.claims에 문서별 출처와 일자, 버전, 링크를 포함한다. 원문·내부 오류는 중계하지 않는다.
NO_DATA 및 INSUFFICIENT_EVIDENCE는 근거 부족으로 표시한다. 신뢰할 수 없는 링크나
계약 위반은 AGENT_UNAVAILABLE로 처리한다. AGENT #60 배포 후 활성화한다.
