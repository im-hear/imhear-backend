CREATE TABLE members (
    id VARCHAR(36) NOT NULL PRIMARY KEY,
    email VARCHAR(254) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    display_name VARCHAR(30) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    status VARCHAR(16) NOT NULL,
    investment_profile_consent BOOLEAN NOT NULL,
    consented_at DATETIME(6) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    verified_at DATETIME(6),
    verification_generation BIGINT NOT NULL DEFAULT 0,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uk_member_email UNIQUE (email),
    CONSTRAINT ck_member_status CHECK (status IN ('PENDING', 'ACTIVE'))
);
CREATE TABLE email_verifications (
    id VARCHAR(36) NOT NULL PRIMARY KEY,
    member_id VARCHAR(36) NOT NULL,
    token_hash VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    generation BIGINT NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    used_at DATETIME(6),
    CONSTRAINT uk_email_verification_hash UNIQUE (token_hash),
    CONSTRAINT fk_email_verification_member FOREIGN KEY (member_id) REFERENCES members(id),
    INDEX ix_email_verification_expiry (expires_at),
    INDEX ix_email_verification_member (member_id)
);
