ALTER TABLE email_verifications
    ADD COLUMN binding_hash VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin;
-- 세션 결합 전 코드의 재사용을 막고 재발급 경로로만 복구한다.
UPDATE email_verifications
    SET binding_hash = REPEAT('0', 64), used_at = COALESCE(used_at, UTC_TIMESTAMP(6));
ALTER TABLE email_verifications MODIFY binding_hash VARCHAR(64)
    CHARACTER SET ascii COLLATE ascii_bin NOT NULL;
