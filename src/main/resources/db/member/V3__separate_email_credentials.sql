CREATE TABLE email_credentials (
    member_id VARCHAR(36) NOT NULL PRIMARY KEY,
    password_hash VARCHAR(255) NOT NULL,
    CONSTRAINT fk_email_credential_member FOREIGN KEY (member_id) REFERENCES members(id)
);
INSERT INTO email_credentials (member_id, password_hash)
    SELECT id, password_hash FROM members;
ALTER TABLE members DROP COLUMN password_hash;
