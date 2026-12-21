CREATE TABLE order_drafts (
    draft_id VARCHAR(36) NOT NULL PRIMARY KEY,
    member_id VARCHAR(36) NOT NULL,
    account_id VARCHAR(36) NOT NULL,
    request_key VARCHAR(36) NOT NULL,
    symbol VARCHAR(6) NOT NULL,
    side VARCHAR(4) NOT NULL,
    order_type VARCHAR(6) NOT NULL,
    limit_price BIGINT,
    quantity BIGINT NOT NULL,
    reference_price BIGINT NOT NULL,
    estimated_amount DECIMAL(24, 0) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    CONSTRAINT fk_order_draft_member FOREIGN KEY (member_id) REFERENCES members(id),
    CONSTRAINT uk_order_draft_request UNIQUE (member_id, account_id, request_key),
    CONSTRAINT ck_order_draft_side CHECK (side IN ('BUY', 'SELL')),
    CONSTRAINT ck_order_draft_price CHECK (
        (order_type = 'MARKET' AND limit_price IS NULL) OR
        (order_type = 'LIMIT' AND limit_price IS NOT NULL AND limit_price = reference_price)
    ),
    CONSTRAINT ck_order_draft_quantity CHECK (quantity BETWEEN 1 AND 999999999999),
    CONSTRAINT ck_order_draft_reference CHECK (reference_price BETWEEN 1 AND 999999999999),
    CONSTRAINT ck_order_draft_amount CHECK (
        estimated_amount = CAST(reference_price AS DECIMAL(12, 0)) * quantity
    ),
    CONSTRAINT ck_order_draft_expiry CHECK (expires_at > created_at)
);
