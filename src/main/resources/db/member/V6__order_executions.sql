CREATE TABLE order_executions (
    draft_id VARCHAR(36) NOT NULL PRIMARY KEY,
    member_id VARCHAR(36) NOT NULL,
    account_id VARCHAR(36) NOT NULL,
    claim_token VARCHAR(36) NOT NULL,
    status VARCHAR(12) NOT NULL,
    order_number VARCHAR(32),
    updated_at DATETIME(6) NOT NULL,
    pending_account VARCHAR(36) GENERATED ALWAYS AS
        (CASE WHEN status IN ('SUBMITTING', 'UNKNOWN') THEN account_id ELSE NULL END) STORED,
    CONSTRAINT fk_execution_draft FOREIGN KEY (draft_id) REFERENCES order_drafts(draft_id),
    CONSTRAINT uk_execution_pending UNIQUE (pending_account),
    CONSTRAINT ck_execution_status CHECK (status IN ('SUBMITTING', 'ACCEPTED', 'REJECTED', 'UNKNOWN')),
    CONSTRAINT ck_execution_number CHECK (
        (status = 'ACCEPTED' AND order_number IS NOT NULL AND CHAR_LENGTH(TRIM(order_number)) > 0)
        OR (status <> 'ACCEPTED' AND order_number IS NULL)
    )
);

CREATE TABLE order_execution_outbox (
    draft_id VARCHAR(36) NOT NULL,
    status VARCHAR(12) NOT NULL,
    occurred_at DATETIME(6) NOT NULL,
    published_at DATETIME(6),
    PRIMARY KEY (draft_id, status),
    INDEX ix_execution_outbox_unpublished (published_at, occurred_at),
    CONSTRAINT fk_execution_outbox FOREIGN KEY (draft_id) REFERENCES order_executions(draft_id)
);
