-- 기존 선점 및 결과 행은 유지하고 회원·계좌가 초안과 일치하는 실행만 허용한다.
ALTER TABLE order_drafts
    ADD CONSTRAINT uk_draft_owner UNIQUE (draft_id, member_id, account_id);

ALTER TABLE order_executions
    ADD COLUMN failure_code VARCHAR(80),
    ADD CONSTRAINT fk_execution_owner FOREIGN KEY (draft_id, member_id, account_id)
        REFERENCES order_drafts (draft_id, member_id, account_id),
    ADD CONSTRAINT uk_execution_claim UNIQUE (draft_id, claim_token),
    ADD CONSTRAINT uk_execution_result UNIQUE (draft_id, status, updated_at),
    ADD CONSTRAINT ck_execution_exact_status CHECK (
        CAST(status AS BINARY) IN ('SUBMITTING', 'ACCEPTED', 'REJECTED', 'UNKNOWN')
    ),
    ADD CONSTRAINT ck_execution_numeric_number CHECK (
        order_number IS NULL OR (
            CHAR_LENGTH(order_number) BETWEEN 1 AND 20
            AND NOT REGEXP_LIKE(order_number, '[^0-9]', 'c')
            AND REGEXP_LIKE(order_number, '[1-9]', 'c')
        )
    ),
    ADD CONSTRAINT ck_execution_failure CHECK (
        failure_code IS NULL OR (
            status = 'REJECTED' AND REGEXP_LIKE(failure_code, '^[A-Z]', 'c')
            AND NOT REGEXP_LIKE(failure_code, '[^A-Z0-9_]', 'c')
        )
    );

ALTER TABLE order_execution_outbox ADD COLUMN claim_token VARCHAR(36);

UPDATE order_execution_outbox o
JOIN order_executions e ON e.draft_id = o.draft_id
SET o.claim_token = e.claim_token;

-- 선점 이벤트는 실행의 식별자를 고정한다. 결과 이벤트는 상태와 시각도 고정한다.
-- SUBMITTING에는 결과 FK를 적용하지 않아 최초 결과 변경만 허용한다.
ALTER TABLE order_execution_outbox
    MODIFY COLUMN claim_token VARCHAR(36) NOT NULL,
    ADD COLUMN result_status VARCHAR(12) GENERATED ALWAYS AS
        (CASE WHEN status = 'SUBMITTING' THEN NULL ELSE status END) STORED,
    ADD CONSTRAINT ck_execution_event_status CHECK (
        CAST(status AS BINARY) IN ('SUBMITTING', 'ACCEPTED', 'REJECTED', 'UNKNOWN')
    ),
    ADD CONSTRAINT fk_execution_event_claim FOREIGN KEY (draft_id, claim_token)
        REFERENCES order_executions (draft_id, claim_token),
    ADD CONSTRAINT fk_execution_event_result FOREIGN KEY (draft_id, result_status, occurred_at)
        REFERENCES order_executions (draft_id, status, updated_at);
