package com.imhear.backend.domain.market.events;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.sql.DriverManager;
import java.util.UUID;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import tools.jackson.databind.json.JsonMapper;

@EnabledIfEnvironmentVariable(named = "PIPELINE_INTEGRATION", matches = "true")
class QuoteEventStoreIntegrationTests {
    static final String ROOT = "jdbc:mysql://127.0.0.1:13306/";
    String schema;
    QuoteEventStore store;
    QuoteEventProcessor processor;
    long offset;

    @BeforeEach
    void setup() throws Exception {
        schema = "be17_" + UUID.randomUUID().toString().replace("-", "");
        try (var db = DriverManager.getConnection(ROOT, "root", "local-root-only");
                var sql = db.createStatement()) {
            sql.execute("CREATE DATABASE " + schema);
        }
        store = open();
        processor = new QuoteEventProcessor(new QuoteEventDecoder(QuoteEventDecoderTests.DATASET), store);
    }

    QuoteEventStore open() {
        return new QuoteEventStore(
                ROOT + schema + "?connectionTimeZone=UTC&connectTimeout=2000&socketTimeout=3000",
                "root",
                "local-root-only");
    }

    @AfterEach
    void cleanup() throws Exception {
        if (store != null) {
            store.close();
        }
        try (var db = DriverManager.getConnection(ROOT, "root", "local-root-only");
                var sql = db.createStatement()) {
            sql.execute("DROP DATABASE " + schema);
        }
    }

    EventRecord record(String json) {
        return new EventRecord(
                "imhear." + QuoteEventDecoderTests.DATASET + ".derived.v1",
                0,
                offset++,
                "005930".getBytes(StandardCharsets.UTF_8),
                json.getBytes(StandardCharsets.UTF_8));
    }

    static String changed(String source, String order, String price) throws Exception {
        var mapper = JsonMapper.builder().build();
        var root = (tools.jackson.databind.node.ObjectNode) mapper.readTree(QuoteEventDecoderTests.example());
        var data = (tools.jackson.databind.node.ObjectNode) root.get("data");
        data.put("sourceEventId", source);
        data.put("orderKey", order);
        data.put("price", price);
        root.put(
                "eventId",
                QuoteEventDecoder.sha256((QuoteEventDecoderTests.DATASET + ":005930:quote.updated:" + source)
                        .getBytes(StandardCharsets.UTF_8)));
        return mapper.writeValueAsString(root);
    }

    @Test
    void persistsLatestAndOutboxAtomicallyAndDeduplicatesAfterRestart() throws Exception {
        var record = record(QuoteEventDecoderTests.example());
        assertEquals(ProcessingResult.APPLIED, processor.process(record));
        store.close();
        store = open();
        processor = new QuoteEventProcessor(new QuoteEventDecoder(QuoteEventDecoderTests.DATASET), store);
        assertEquals(ProcessingResult.DUPLICATE, processor.process(record));
        assertEquals(
                "70000",
                store.latest(QuoteEventDecoderTests.DATASET, "005930")
                        .orElseThrow()
                        .price());
        assertEquals(1, store.pendingChanges(10).size());
    }

    @Test
    void ignoresOlderEventsAndQuarantinesBothCollisionKinds() throws Exception {
        String raw = QuoteEventDecoderTests.example();
        processor.process(record(raw));
        assertEquals(
                ProcessingResult.STALE,
                processor.process(record(changed("b".repeat(64), "202612070000010000000000000000000102", "60000"))));
        assertEquals(ProcessingResult.QUARANTINED, processor.process(record(raw.replace("70000", "80000"))));
        assertEquals(
                ProcessingResult.QUARANTINED,
                processor.process(record(changed("c".repeat(64), "202612070000010000000000000000000103", "80000"))));
        assertEquals(
                "70000",
                store.latest(QuoteEventDecoderTests.DATASET, "005930")
                        .orElseThrow()
                        .price());
        assertEquals(1, store.pendingChanges(10).size());
        assertEquals(2, count("be_quote_quarantine"));
    }

    @Test
    void rollbackRestoresLatestAndSeenWhenOutboxWriteFails() throws Exception {
        processor.process(record(QuoteEventDecoderTests.example()));
        sql("RENAME TABLE be_quote_delivery_outbox TO unavailable_outbox");
        var newer = record(changed("d".repeat(64), "202612070000010000000000000000000104", "71000"));
        assertThrows(RuntimeException.class, () -> processor.process(newer));
        sql("RENAME TABLE unavailable_outbox TO be_quote_delivery_outbox");
        assertEquals(
                "70000",
                store.latest(QuoteEventDecoderTests.DATASET, "005930")
                        .orElseThrow()
                        .price());
        assertEquals(1, count("be_quote_seen"));
        assertEquals(ProcessingResult.APPLIED, processor.process(newer));
    }

    @Test
    void concurrentFirstDeliveryDoesNotRegressOrDuplicate() throws Exception {
        var a = record(QuoteEventDecoderTests.example());
        var b = record(changed("d".repeat(64), "202612070000010000000000000000000104", "71000"));
        try (var pool = Executors.newFixedThreadPool(4)) {
            var tasks = java.util.List.of(
                    pool.submit(() -> processor.process(a)),
                    pool.submit(() -> processor.process(b)),
                    pool.submit(() -> processor.process(a)),
                    pool.submit(() -> processor.process(b)));
            for (var task : tasks) {
                task.get();
            }
        }
        assertEquals(
                "71000",
                store.latest(QuoteEventDecoderTests.DATASET, "005930")
                        .orElseThrow()
                        .price());
        assertEquals(2, count("be_quote_seen"));
        assertTrue(store.pendingChanges(10).size() <= 2);
    }

    @Test
    void durableQuarantineAndDeferredTypesAreIdempotent() throws Exception {
        var invalid = record("not-json");
        assertEquals(ProcessingResult.QUARANTINED, processor.process(invalid));
        assertEquals(ProcessingResult.QUARANTINED, processor.process(invalid));
        assertEquals(
                ProcessingResult.DEFERRED_BAR,
                processor.process(record(QuoteEventDecoderTests.example().replace("quote.updated", "bar.updated"))));
        assertEquals(
                ProcessingResult.DEFERRED_ALERT,
                processor.process(record(QuoteEventDecoderTests.example().replace("quote.updated", "price.alert"))));
        assertEquals(3, count("be_quote_quarantine"));
        assertTrue(store.latest(QuoteEventDecoderTests.DATASET, "005930").isEmpty());
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledIfSystemProperty(named = "market.benchmark", matches = "true")
    void measureNewEventPersistence() throws Exception {
        long[] samples = new long[100];
        long started = 0;
        for (int i = 0; i < 120; i++) {
            String source = String.format(java.util.Locale.ROOT, "%064x", i + 1);
            String order = "20261207000001000000" + String.format(java.util.Locale.ROOT, "%016d", i + 1);
            var input = record(changed(source, order, "70000"));
            if (i == 20) {
                started = System.nanoTime();
            }
            long before = System.nanoTime();
            assertEquals(ProcessingResult.APPLIED, processor.process(input));
            if (i >= 20) {
                samples[i - 20] = System.nanoTime() - before;
            }
        }
        double elapsed = (System.nanoTime() - started) / 1e9;
        java.util.Arrays.sort(samples);
        System.out.printf(
                "BENCH quote-event-mysql n=100 p50=%.3fms p95=%.3fms throughput=%.2f/s errors=0%n",
                samples[50] / 1e6, samples[95] / 1e6, 100 / elapsed);
        try (var db = DriverManager.getConnection(ROOT + schema, "root", "local-root-only");
                var sql = db.createStatement();
                var rs = sql.executeQuery(
                        "EXPLAIN SELECT payload FROM be_quote_latest WHERE dataset='replay-kiwoom-quote-example' AND symbol='005930'")) {
            assertTrue(rs.next());
            assertEquals("PRIMARY", rs.getString("key"));
            assertEquals("const", rs.getString("type"));
        }
    }

    @Test
    void quarantinedOrderCollisionReservesItsIdentityAcrossRestart() throws Exception {
        processor.process(record(QuoteEventDecoderTests.example()));
        String conflict = changed("c".repeat(64), "202612070000010000000000000000000103", "80000");
        assertEquals(ProcessingResult.QUARANTINED, processor.process(record(conflict)));
        store.close();
        store = open();
        processor = new QuoteEventProcessor(new QuoteEventDecoder(QuoteEventDecoderTests.DATASET), store);
        String altered = changed("c".repeat(64), "202612070000010000000000000000000104", "80000");
        assertEquals(ProcessingResult.QUARANTINED, processor.process(record(altered)));
        assertEquals(ProcessingResult.QUARANTINED, processor.process(record(conflict)));
        assertEquals(
                "70000",
                store.latest(QuoteEventDecoderTests.DATASET, "005930")
                        .orElseThrow()
                        .price());
        assertEquals(1, store.pendingChanges(10).size());
    }

    @Test
    void dispatcherLockIsExclusiveAndAcknowledgementUsesExactIds() throws Exception {
        try (var lock = store.acquireDispatcherLock()) {
            lock.verify();
            assertThrows(RuntimeException.class, () -> store.acquireDispatcherLock());
            processor.process(record(QuoteEventDecoderTests.example()));
            var pending = store.pendingChanges(10).getFirst();
            assertThrows(RuntimeException.class, () -> lock.acknowledgeDelivery(pending.id() + 1));
            assertEquals(1, store.pendingChanges(10).size());
            lock.acknowledgeDelivery(pending.id());
            lock.acknowledgeDelivery(pending.id());
            assertTrue(store.pendingChanges(10).isEmpty());
        }
        try (var reacquired = store.acquireDispatcherLock()) {
            reacquired.verify();
        }
    }

    @Test
    void lateCommitWithSmallerOutboxIdIsStillDispatched() throws Exception {
        try (var lock = store.acquireDispatcherLock();
                var first = DriverManager.getConnection(ROOT + schema, "root", "local-root-only")) {
            first.setAutoCommit(false);
            try (var insert = first.prepareStatement(
                    "INSERT INTO be_quote_delivery_outbox(event_id,dataset,symbol,payload) VALUES (?,?,?,?)")) {
                insert.setString(1, "a".repeat(64));
                insert.setString(2, QuoteEventDecoderTests.DATASET);
                insert.setString(3, "005930");
                insert.setString(4, QuoteEventDecoderTests.example());
                insert.executeUpdate();
            }
            processor.process(record(QuoteEventDecoderTests.example()));
            var visible = store.pendingChanges(10);
            assertEquals(1, visible.size());
            long newerId = visible.getFirst().id();
            lock.acknowledgeDelivery(newerId);
            first.commit();
            var late = store.pendingChanges(10);
            assertEquals(1, late.size());
            assertTrue(late.getFirst().id() < newerId);
            lock.acknowledgeDelivery(late.getFirst().id());
            assertTrue(store.pendingChanges(10).isEmpty());
        }
    }

    @Test
    void lostDispatcherSessionCannotAcknowledgeAfterReplacementAcquiresLock() throws Exception {
        try (var oldLock = store.acquireDispatcherLock()) {
            oldLock.verify();
            processor.process(record(QuoteEventDecoderTests.example()));
            long id = store.pendingChanges(10).getFirst().id();
            long owner;
            try (var db = DriverManager.getConnection(ROOT + schema, "root", "local-root-only");
                    var query = db.createStatement();
                    var rows = query.executeQuery(
                            "SELECT IS_USED_LOCK(SHA2(CONCAT('imhear-quote-sse:', DATABASE()),256))")) {
                assertTrue(rows.next());
                owner = rows.getLong(1);
            }
            sql("KILL CONNECTION " + owner);
            try (var replacement = open();
                    var newLock = replacement.acquireDispatcherLock()) {
                newLock.verify();
                assertThrows(RuntimeException.class, () -> oldLock.acknowledgeDelivery(id));
                assertEquals(1, replacement.pendingChanges(10).size());
                newLock.acknowledgeDelivery(id);
                assertTrue(replacement.pendingChanges(10).isEmpty());
            }
        }
    }

    long count(String table) throws Exception {
        try (var db = DriverManager.getConnection(ROOT + schema, "root", "local-root-only");
                var st = db.createStatement();
                var rs = st.executeQuery("SELECT COUNT(*) FROM " + table)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    void sql(String statement) throws Exception {
        try (var db = DriverManager.getConnection(ROOT + schema, "root", "local-root-only");
                var st = db.createStatement()) {
            st.execute(statement);
        }
    }
}
