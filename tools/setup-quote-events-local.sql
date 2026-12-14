-- Local Compose only. Run as the local MySQL administrator, never against production.
CREATE DATABASE IF NOT EXISTS imhear_be_events CHARACTER SET utf8mb4;
CREATE USER IF NOT EXISTS 'be_quote_consumer'@'%' IDENTIFIED BY 'local-quote-events-only';
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, REFERENCES
ON imhear_be_events.* TO 'be_quote_consumer'@'%';
