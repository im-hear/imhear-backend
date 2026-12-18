package com.imhear.backend.domain.documents;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

public final class DocumentPgFixture implements AutoCloseable {
    public final String schema =
            "backend_documents_test_" + UUID.randomUUID().toString().replace("-", "");
    private Connection owner;
    private boolean owned;

    public String url() {
        return System.getenv("DOCUMENTS_TEST_URL");
    }

    public String readerUrl() {
        return url() + (url().contains("?") ? "&" : "?") + "currentSchema=" + schema;
    }

    public String readerUser() {
        return System.getenv("DOCUMENTS_TEST_READER_USER");
    }

    public String readerPassword() {
        return System.getenv("DOCUMENTS_TEST_READER_PASSWORD");
    }

    public void start() throws SQLException {
        owner = DriverManager.getConnection(
                url(), System.getenv("DOCUMENTS_TEST_OWNER_USER"), System.getenv("DOCUMENTS_TEST_OWNER_PASSWORD"));
        try (var statement = owner.createStatement()) {
            try (var rs = statement.executeQuery("SELECT current_database()")) {
                rs.next();
                if (!rs.getString(1).endsWith("_test")) {
                    throw new IllegalStateException("Isolated *_test DB required");
                }
            }
            statement.execute("CREATE SCHEMA " + schema);
            owned = true;
            statement.execute("SET search_path=" + schema);
            statement.execute(
                    """
                    CREATE TABLE naver_news_documents(
                      document_id char(64) PRIMARY KEY, original_url varchar(2048) NOT NULL,
                      fingerprint char(64) NOT NULL,revision int NOT NULL,published_at timestamptz NOT NULL,
                      first_collected_at timestamptz NOT NULL,last_collected_at timestamptz NOT NULL,payload json NOT NULL);
                    CREATE INDEX naver_news_date ON naver_news_documents(published_at);
                    CREATE TABLE naver_news_symbols(document_id char(64),symbol char(6),query_hash char(64),
                      search_query varchar(200),PRIMARY KEY(document_id,symbol,query_hash));
                    CREATE TABLE naver_news_search_snapshots(document_id char(64),symbol char(6),query_hash char(64),
                      collected_at timestamptz,payload json,PRIMARY KEY(document_id,symbol,query_hash));
                    CREATE TABLE dart_corporations(corp_code char(8) PRIMARY KEY,stock_code char(6),name varchar(300),
                      modified_on date,collected_at timestamptz);
                    CREATE INDEX dart_corporation_symbol ON dart_corporations(stock_code);
                    CREATE TABLE dart_disclosures(receipt_no char(14) PRIMARY KEY,corp_code char(8),stock_code char(6),
                      title varchar(1000),receipt_date date,fingerprint char(64),revision int,payload json,
                      first_collected_at timestamptz,last_collected_at timestamptz);
                    CREATE INDEX dart_symbol_date ON dart_disclosures(stock_code,receipt_date);
                    CREATE TABLE private_worker_state(value text);
                    """);
            String role = readerUser();
            if (role == null || !role.matches("[a-z][a-z0-9_]{0,62}")) {
                throw new IllegalStateException("Invalid reader role");
            }
            statement.execute("GRANT USAGE ON SCHEMA " + schema + " TO " + role);
            statement.execute("GRANT SELECT ON naver_news_documents,naver_news_symbols,naver_news_search_snapshots,"
                    + "dart_disclosures,dart_corporations TO " + role);
            statement.execute(
                    """
                    INSERT INTO dart_corporations VALUES('00126380','005930','Company A','2026-12-14',now());
                    INSERT INTO dart_disclosures VALUES
                      ('20261214000001','00126380','005930','Disclosure A','2026-12-14',repeat('a',64),1,
                       '{"companyName":"Company A"}',now(),now()),
                      ('20261214000002','00126380','005930','Disclosure B','2026-12-14',repeat('b',64),1,
                       '{"companyName":"Company A"}',now(),now()),
                      ('20261213000001','00126380','005930','Disclosure C','2026-12-13',repeat('c',64),1,
                       '{"companyName":"Company A"}',now(),now());
                    """);
        }
    }

    public void news(String id, String symbol, String query, String passage, Instant observed) throws SQLException {
        var time = OffsetDateTime.ofInstant(observed, ZoneOffset.UTC);
        try (var insert = owner.prepareStatement(
                """
                INSERT INTO naver_news_documents VALUES(?, ?, ?, 1, '2026-12-14 00:00:00+00', ?, ?,
                  json_build_object('title',?::text,'providerUrl',?::text))
                ON CONFLICT(document_id) DO NOTHING
                """)) {
            insert.setString(1, id);
            insert.setString(2, "https://example.test/" + id);
            insert.setString(3, id);
            insert.setObject(4, time);
            insert.setObject(5, time);
            insert.setString(6, "Article " + id.charAt(0));
            insert.setString(7, "https://provider.example.test/" + id);
            insert.executeUpdate();
        }
        String hash = UUID.nameUUIDFromBytes(query.getBytes(java.nio.charset.StandardCharsets.UTF_8))
                .toString()
                .replace("-", "")
                .repeat(2);
        try (var insert = owner.prepareStatement("INSERT INTO naver_news_symbols VALUES(?,?,?,?)")) {
            insert.setString(1, id);
            insert.setString(2, symbol);
            insert.setString(3, hash);
            insert.setString(4, query);
            insert.executeUpdate();
        }
        if (passage != null) {
            try (var insert = owner.prepareStatement(
                    """
                    INSERT INTO naver_news_search_snapshots VALUES(?,?,?,?,json_build_object(
                      'summary',?::text,'summaryType','provider-search-snippet','contentHash',?::text))
                    """)) {
                insert.setString(1, id);
                insert.setString(2, symbol);
                insert.setString(3, hash);
                insert.setObject(4, time);
                insert.setString(5, passage);
                insert.setString(6, id);
                insert.executeUpdate();
            }
        }
    }

    public Connection owner() {
        return owner;
    }

    @Override
    public void close() throws SQLException {
        if (owner != null) {
            try {
                if (owned) {
                    try (var statement = owner.createStatement()) {
                        statement.execute("DROP SCHEMA " + schema + " CASCADE");
                    }
                }
            } finally {
                owner.close();
            }
        }
    }
}
