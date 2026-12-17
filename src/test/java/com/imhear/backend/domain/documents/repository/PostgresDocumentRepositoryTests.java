package com.imhear.backend.domain.documents.repository;

import static org.junit.jupiter.api.Assertions.*;

import com.imhear.backend.domain.documents.DocumentPgFixture;
import com.imhear.backend.domain.documents.config.DocumentDataSources;
import com.imhear.backend.domain.documents.config.DocumentSettings;
import com.imhear.backend.domain.documents.domain.DocumentQuery;
import com.imhear.backend.domain.documents.service.DocumentService;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

@EnabledIfEnvironmentVariable(named = "DOCUMENTS_INTEGRATION", matches = "true")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PostgresDocumentRepositoryTests {
    private final DocumentPgFixture fixture = new DocumentPgFixture();
    private HikariDataSource source;
    private PostgresDocumentRepository store;

    @BeforeAll
    void prepare() throws Exception {
        fixture.start();
        var now = Instant.parse("2026-12-14T01:00:00Z");
        fixture.news("a".repeat(64), "005930", "first", "A passage", now);
        fixture.news("a".repeat(64), "005930", "second", "Latest A passage", now.plusSeconds(1));
        fixture.news("a".repeat(64), "000660", "other", "Other company passage", now.plusSeconds(2));
        fixture.news("b".repeat(64), "005930", "first", "B passage", now);
        fixture.news("c".repeat(64), "005930", "missing", null, now);
        source = DocumentDataSources.open(
                new DocumentSettings(true, fixture.readerUrl(), fixture.readerUser(), fixture.readerPassword(), 4));
        store = new PostgresDocumentRepository(new NamedParameterJdbcTemplate(source));
    }

    @AfterAll
    void cleanup() throws Exception {
        if (source != null) source.close();
        fixture.close();
    }

    @Test
    void sameArticleHasOneRowAndUsesOnlyRequestedSymbolsLatestPassage() {
        var rows = store.news(DocumentQuery.parse(DocumentQuery.Kind.NEWS, "005930", 20, null));
        assertEquals(3, rows.size());
        assertEquals(
                List.of("c", "b", "a"),
                rows.stream().map(n -> n.id().substring(11, 12)).toList());
        var a = rows.getLast();
        assertEquals("Latest A passage", a.summary());
        assertEquals("second", a.searchQuery());
        assertEquals("provider-search-snippet", a.summaryType());
        assertNull(rows.getFirst().summary());
        assertNull(rows.getFirst().searchQuery());
        assertNull(rows.getFirst().summaryObservedAt());
        assertNull(rows.getFirst().summaryContentHash());
        assertEquals("Company A", a.companyName());
    }

    @Test
    void keysetPagesAndDateOnlyDisclosuresAreStableOnTies() {
        var service = new DocumentService(store);
        var first = service.news("005930", 1, null);
        var second = service.news("005930", 1, first.nextCursor());
        assertNotEquals(first.items().getFirst().id(), second.items().getFirst().id());
        var filings = service.disclosures("005930", 1, null);
        assertEquals("20261214000002", filings.items().getFirst().receiptNo());
        assertEquals("2026-12-14", filings.items().getFirst().publishedDate().toString());
        var next = service.disclosures("005930", 1, filings.nextCursor());
        assertEquals("20261214000001", next.items().getFirst().receiptNo());
        assertTrue(service.news("999999", 20, null).items().isEmpty());
    }

    @Test
    void poolAndActualRoleCannotWriteOrReadWorkerPrivateTables() throws Exception {
        try (var connection = source.getConnection();
                var statement = connection.createStatement()) {
            assertTrue(connection.isReadOnly());
            try (var rs = statement.executeQuery("SHOW default_transaction_read_only")) {
                rs.next();
                assertEquals("on", rs.getString(1));
            }
            assertThrows(
                    SQLException.class,
                    () -> statement.executeUpdate("UPDATE naver_news_documents SET revision=revision WHERE false"));
        }
        try (var connection = DriverManager.getConnection(
                        fixture.readerUrl(), fixture.readerUser(), fixture.readerPassword());
                var statement = connection.createStatement()) {
            assertThrows(
                    SQLException.class,
                    () -> statement.executeUpdate("UPDATE naver_news_documents SET revision=revision WHERE false"));
            assertThrows(SQLException.class, () -> statement.executeQuery("SELECT * FROM private_worker_state"));
        }
    }
}
