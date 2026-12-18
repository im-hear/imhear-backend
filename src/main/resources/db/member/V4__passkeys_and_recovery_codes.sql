CREATE TABLE passkey_credentials (
    id VARCHAR(1400) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    member_id VARCHAR(36) NOT NULL,
    credential_record TEXT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    last_used_at DATETIME(6),
    version BIGINT NOT NULL,
    CONSTRAINT fk_passkey_member FOREIGN KEY (member_id) REFERENCES members(id),
    INDEX idx_passkey_member (member_id)
);
CREATE TABLE member_recovery_codes (
    code_hash VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    member_id VARCHAR(36) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    CONSTRAINT fk_recovery_member FOREIGN KEY (member_id) REFERENCES members(id),
    INDEX idx_recovery_member (member_id)
);
