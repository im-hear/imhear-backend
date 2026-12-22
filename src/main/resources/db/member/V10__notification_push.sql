ALTER TABLE notifications ADD COLUMN inserted_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6), ADD INDEX ix_push_time (member_id,inserted_at);

CREATE TABLE notification_devices (
    endpoint_hash CHAR(64) PRIMARY KEY,
    endpoint VARCHAR(2048) CHARACTER SET ascii NOT NULL,
    member_id VARCHAR(36) NOT NULL,
    registered_at DATETIME(6) NOT NULL,
    registration_id VARCHAR(36) NOT NULL UNIQUE,
    INDEX ix_device_member (member_id,registered_at),
    FOREIGN KEY (member_id) REFERENCES members(id) ON DELETE CASCADE
);

CREATE TABLE notification_deliveries (
    registration_id VARCHAR(36) NOT NULL,
    notification_id VARCHAR(36) NOT NULL,
    attempted_at DATETIME(6) NOT NULL,
    PRIMARY KEY (registration_id,notification_id),
    FOREIGN KEY (registration_id) REFERENCES notification_devices(registration_id) ON DELETE CASCADE,
    FOREIGN KEY (notification_id) REFERENCES notifications(id) ON DELETE CASCADE
);
