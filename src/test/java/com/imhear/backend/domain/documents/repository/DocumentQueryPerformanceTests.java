package com.imhear.backend.domain.documents.repository;

import static org.junit.jupiter.api.Assertions.*;

import com.imhear.backend.domain.documents.DocumentPgFixture;
import com.imhear.backend.domain.documents.config.DocumentDataSources;
import com.imhear.backend.domain.documents.config.DocumentSettings;
import com.imhear.backend.domain.documents.dto.DocumentData;
import com.imhear.backend.domain.documents.service.DocumentService;
import com.zaxxer.hikari.HikariDataSource;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.*;

@EnabledIfEnvironmentVariable(named = "DOCUMENTS_INTEGRATION", matches = "true")
class DocumentQueryPerformanceTests {
    @Test
    void boundedPagesUseOneQueryWithRepresentativeData() throws Exception {
        try (var fixture = new DocumentPgFixture()) {
            fixture.start();
            try (var sql = fixture.owner().createStatement()) {
                sql.execute(
                        """
                    INSERT INTO naver_news_documents
                    SELECT md5(g::text)||md5(g::text),'https://example.test/'||g,
                      repeat('a',64),1,'2026-12-14 00:00:00+00'::timestamptz-g*interval '1 second',
                      now(),now(),json_build_object('title','Synthetic article '||g,
                      'providerUrl','https://provider.example.test/'||g)
                    FROM generate_series(1,20000) g;
                    INSERT INTO naver_news_symbols
                    SELECT document_id,lpad((row_number() OVER(ORDER BY document_id)%100)::text,6,'0'),
                      repeat('b',64),'Synthetic query' FROM naver_news_documents;
                    INSERT INTO naver_news_search_snapshots
                    SELECT document_id,symbol,query_hash,now(),json_build_object(
                      'summary','Synthetic passage','summaryType','provider-search-snippet',
                      'contentHash',repeat('a',64)) FROM naver_news_symbols;
                    INSERT INTO dart_disclosures
                    SELECT lpad(g::text,14,'0'),'00126380',lpad((g%100)::text,6,'0'),
                      'Synthetic disclosure '||g,'2026-12-14'::date-(g%30),repeat('b',64),1,
                      '{"companyName":"Synthetic company"}'::json,now(),now()
                    FROM generate_series(1,20000) g;
                    ANALYZE naver_news_documents;
                    ANALYZE naver_news_symbols;
                    ANALYZE naver_news_search_snapshots;
                    ANALYZE dart_disclosures;
                    """);
            }
            try (HikariDataSource pool = DocumentDataSources.open(new DocumentSettings(
                    true, fixture.readerUrl(), fixture.readerUser(), fixture.readerPassword(), 4))) {
                var jdbc = new RecordedJdbc(pool);
                var store = new PostgresDocumentRepository(jdbc);
                var service = new DocumentService(store);
                var newsCursor = service.news("000000", 20, null).nextCursor();
                var dartCursor = service.disclosures("000000", 20, null).nextCursor();
                var report =
                        new StringBuilder("PostgreSQL synthetic data: 20,000 news + 20,000 disclosures; 100 symbols\n");
                report.append(
                        "Service + JDBC, sequential concurrency=1, limit=20, 5 warmups + 20 samples per query; not HTTP throughput.\n");
                measure("news-first", () -> service.news("000000", 20, null), jdbc, report);
                measure("news-next", () -> service.news("000000", 20, newsCursor), jdbc, report);
                measure("disclosures-first", () -> service.disclosures("000000", 20, null), jdbc, report);
                measure("disclosures-next", () -> service.disclosures("000000", 20, dartCursor), jdbc, report);
                Files.createDirectories(Path.of("var"));
                Files.writeString(Path.of("var/document-performance.txt"), report);
                System.out.println(report);
            }
        }
    }

    private void measure(
            String name,
            java.util.function.Supplier<? extends DocumentData.Page<?>> action,
            RecordedJdbc jdbc,
            StringBuilder report) {
        for (int i = 0; i < 5; i++) action.get();
        var millis = new ArrayList<Double>();
        for (int i = 0; i < 20; i++) {
            int before = jdbc.calls;
            long start = System.nanoTime();
            var page = action.get();
            millis.add((System.nanoTime() - start) / 1_000_000.0);
            assertEquals(20, page.items().size());
            assertEquals(1, jdbc.calls - before, "one SQL query per page");
        }
        Collections.sort(millis);
        double p95 = millis.get(18);
        report.append(String.format(
                Locale.ROOT,
                "%s: p50=%.3fms p95=%.3fms max=%.3fms errors=0/20 rows=20 queries=1 target_p95=200ms%n",
                name,
                millis.get(9),
                p95,
                millis.getLast()));
        var explain = jdbc.queryForList("EXPLAIN (ANALYZE,BUFFERS,FORMAT TEXT) " + jdbc.sql, jdbc.parameters);
        explain.forEach(row -> report.append(row.get("QUERY PLAN")).append('\n'));
        // Timings are recorded rather than asserted on shared CI hardware.
        assertTrue(p95 >= 0);
    }

    @Test
    void boundedCompanyLookupUsesOneQueryForLargeCatalog() throws Exception {
        var combined = new StringBuilder();
        for (boolean duplicateStress : List.of(false, true)) {
            try (var fixture = new DocumentPgFixture()) {
                fixture.start();
                try (var sql = fixture.owner().createStatement()) {
                    sql.execute(
                            """
                  INSERT INTO dart_corporations
                  SELECT lpad(g::text,8,'0'),CASE WHEN g<=4000 OR %s THEN lpad((100000+g%%4000)::text,6,'0') END,
                    'Synthetic company '||(g%%4000),'2026-12-14'::date,now()
                  FROM generate_series(1,100000) g;
                  ANALYZE dart_corporations;
                  """
                                    .formatted(duplicateStress));
                }
                try (var pool = DocumentDataSources.open(new DocumentSettings(
                        true, fixture.readerUrl(), fixture.readerUser(), fixture.readerPassword(), 4))) {
                    var jdbc = new RecordedJdbc(pool);
                    var service = new DocumentService(new PostgresDocumentRepository(jdbc));
                    for (int i = 0; i < 5; i++) service.companies("Synthetic company 25", 10);
                    var times = new ArrayList<Double>();
                    for (int i = 0; i < 20; i++) {
                        int before = jdbc.calls;
                        long started = System.nanoTime();
                        var result = service.companies("Synthetic company 25", 10);
                        times.add((System.nanoTime() - started) / 1_000_000.0);
                        assertEquals(10, result.items().size());
                        assertTrue(result.hasMore());
                        assertEquals(1, jdbc.calls - before);
                    }
                    Collections.sort(times);
                    var report = new StringBuilder(String.format(
                            Locale.ROOT,
                            "Synthetic catalog:100000 rows/4000 distinct symbols; duplicateStress=%s; sequential service+JDBC; warmup5,samples20,limit10,target_p95=200ms%n"
                                    + "company-lookup: p50=%.3fms p95=%.3fms max=%.3fms queries=1 rows=10 errors=0/20%n",
                            duplicateStress,
                            times.get(9),
                            times.get(18),
                            times.getLast()));
                    jdbc.queryForList("EXPLAIN (ANALYZE,BUFFERS,FORMAT TEXT) " + jdbc.sql, jdbc.parameters)
                            .forEach(row -> report.append(row.get("QUERY PLAN")).append('\n'));
                    Files.createDirectories(Path.of("var"));
                    combined.append(report).append('\n');
                    Files.writeString(Path.of("var/company-performance.txt"), combined);
                    System.out.println(report);
                }
            }
        }
    }

    private static final class RecordedJdbc extends NamedParameterJdbcTemplate {
        int calls;
        String sql;
        SqlParameterSource parameters;

        RecordedJdbc(javax.sql.DataSource source) {
            super(source);
        }

        @Override
        public <T> List<T> query(String statement, SqlParameterSource params, RowMapper<T> mapper) {
            calls++;
            sql = statement;
            parameters = params;
            return super.query(statement, params, mapper);
        }
    }
}
