-- V6·V7 실행은 사용자가 처음 재조회한 실행 요청 키와 연결한다. 임의 키를 소급 발급하지 않는다.
ALTER TABLE order_executions
    ADD CONSTRAINT uk_execution_owner UNIQUE (draft_id, member_id, account_id);

CREATE TABLE order_execution_keys (
    member_id VARCHAR(36) NOT NULL,
    request_key VARCHAR(36) NOT NULL,
    account_id VARCHAR(36) NOT NULL,
    draft_id VARCHAR(36) NOT NULL,
    PRIMARY KEY (member_id, request_key),
    CONSTRAINT fk_execution_key_owner FOREIGN KEY (draft_id, member_id, account_id)
        REFERENCES order_executions (draft_id, member_id, account_id),
    CONSTRAINT ck_execution_request_uuid CHECK (
        CHAR_LENGTH(request_key) = 36
        AND REGEXP_LIKE(request_key, '^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$', 'c')
    )
);
