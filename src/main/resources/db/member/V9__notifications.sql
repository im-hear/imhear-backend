CREATE TABLE notification_settings (
    member_id VARCHAR(36) PRIMARY KEY,
    trade_alerts BOOLEAN NOT NULL DEFAULT TRUE,
    news_alerts BOOLEAN NOT NULL DEFAULT FALSE,
    disclosure_alerts BOOLEAN NOT NULL DEFAULT FALSE,
    watched VARCHAR(64) NOT NULL DEFAULT '',
    watch_since DATETIME(6) NOT NULL,
    FOREIGN KEY (member_id) REFERENCES members(id) ON DELETE CASCADE
);

CREATE TABLE notification_rules (
    id VARCHAR(36) PRIMARY KEY,
    member_id VARCHAR(36) NOT NULL,
    symbol VARCHAR(6) NOT NULL,
    direction VARCHAR(5) NOT NULL,
    target BIGINT NOT NULL,
    UNIQUE (member_id,symbol,direction,target),
    INDEX ix_rule_lookup (symbol,direction,target),
    CHECK (direction IN ('ABOVE','BELOW') AND target BETWEEN 1 AND 999999999999),
    FOREIGN KEY (member_id) REFERENCES members(id) ON DELETE CASCADE
);

CREATE TABLE notifications (
    id VARCHAR(36) PRIMARY KEY,
    member_id VARCHAR(36) NOT NULL,
    kind VARCHAR(16) NOT NULL,
    symbol VARCHAR(6) NOT NULL,
    message VARCHAR(512) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    is_read BOOLEAN NOT NULL DEFAULT FALSE,
    event_key VARCHAR(128) NOT NULL,
    UNIQUE (member_id,event_key),
    INDEX ix_inbox (member_id,created_at,id),
    INDEX ix_unread (member_id,is_read),
    FOREIGN KEY (member_id) REFERENCES members(id) ON DELETE CASCADE
);

-- Independent of external publication. Do not notify historical orders on rollout.
ALTER TABLE order_execution_outbox
    ADD COLUMN notification_done BOOLEAN NOT NULL DEFAULT FALSE,
    ADD INDEX ix_execution_notifications (notification_done,status,occurred_at);
UPDATE order_execution_outbox SET notification_done = TRUE;
