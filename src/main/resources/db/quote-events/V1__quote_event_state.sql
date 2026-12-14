CREATE TABLE be_quote_latest (
 dataset VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 symbol CHAR(6) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 order_key CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
 source_event_id CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL,
 payload MEDIUMTEXT NULL,
 updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 PRIMARY KEY(dataset,symbol)
) ENGINE=InnoDB;

CREATE TABLE be_quote_seen (
 event_id CHAR(64) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
 fingerprint CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 outcome VARCHAR(24) NOT NULL,
 created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
) ENGINE=InnoDB;

CREATE TABLE be_quote_delivery_outbox (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 event_id CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL UNIQUE,
 dataset VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 symbol CHAR(6) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 payload MEDIUMTEXT NOT NULL,
 created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 delivered_at TIMESTAMP(6) NULL,
 INDEX ix_quote_delivery_pending(delivered_at,id)
) ENGINE=InnoDB;

CREATE TABLE be_quote_quarantine (
 topic VARCHAR(249) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 partition_id INT NOT NULL,
 record_offset BIGINT NOT NULL,
 reason VARCHAR(64) NOT NULL,
 key_bytes VARBINARY(256) NULL,
 value_bytes MEDIUMBLOB NULL,
 value_sha256 CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 original_size INT NOT NULL,
 created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 last_seen_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 PRIMARY KEY(topic,partition_id,record_offset)
) ENGINE=InnoDB;
