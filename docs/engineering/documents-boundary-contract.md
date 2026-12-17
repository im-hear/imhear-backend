# 뉴스·공시 경계 계약 v1

Backend #26 / Frontend #40의 출처 URL·해시·기업코드 계약이다. 제공자 검증에 42개 fixture를 사용한다. 소비자와 맞출 지원 프로필도 이 문서에 정의한다.

- 원본: backend src/test/resources/contracts/document-boundary-v1.json
- 소비자 복사본: frontend src/test-support/contracts/document-boundary-v1.json
- SHA-256: 1a09a365c43e50f9233eeb443d9b0474d4c10877c37fe01931e54526c2735ab8

HTTP(S) 출처 URL은 최대 2048자, 실제 호스트와 0~65535 포트만 허용한다. 명시한 빈 포트, userinfo(빈 userinfo 포함), raw 공백·제어문자·백슬래시·부적절한 URI 문자, percent-encoded 호스트 및 zone ID는 제외한다.
DNS는 STD3 형태, IPv4는 네 개의 표준 십진수 옥텟, IPv6는 대괄호 리터럴을 사용한다. 브라우저의 IPv4 축약·8진수 자동 보정을 허용하지 않는다. 일반 한글 IDN과 Unicode 경로를 검증한다. Java의 URI+IDN 검증과 브라우저 URL은 서로 다른 표준 구현이므로 전체 WHATWG 문법의 동등성을 주장하지 않는다. 지원 프로필을 넓힐 때 양쪽 경계 사례를 함께 추가한다.

contentHash는 소문자 64자리 hex 필수, summaryContentHash는 null 또는 같은 hex, corpCode는 앞자리 0을 포함한 8자리 숫자 문자열이다.
원래 URL/문자열은 검증 후 보존한다. 잘못된 데이터는 200 목록에 포함하지 않고 DOCUMENT_DATA_INVALID / 503 / retryable=false로 처리한다. SQL 구현 오류는 이 경우와 구분해 INTERNAL_ERROR / 500이다.

DocumentBoundaryContractTests는 실제 Repository의 RowMapper를 통과시킨다. 프런트엔드 documents.contract.test.ts는 공개 parseDocumentPage를 통과시킨다. 실제 PostgreSQL+MockMvc 통합 검사는 잘못된 포트가 저장된 경우의 HTTP 응답까지 확인한다.

Backend Maven verify는 이 PR에 포함된다. Frontend #41의 추가 fixture·계약 검사는 현재 별도 로컬 보류 변경이며 이 백엔드 PR에서 배포하지 않는다. 프런트 저장소 검사를 실행했다면 해당 checkout/커밋과 미커밋 변경 여부를 함께 기록한다. 서로 다른 비공개 저장소 사이를 CI가 자동으로 읽는 검사는 없으므로, 계약 변경 PR은 양쪽 fixture의 버전·바이트 SHA와 연결 PR을 확인해야 한다. 배포는 서버/소비자 양쪽이 같은 프로필을 수용한 뒤 진행한다.
