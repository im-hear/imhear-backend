package com.imhear.backend.domain.market.events;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** BE-owned projection/inbox/outbox. Never writes DATA's source tables or Redis. */
public final class QuoteEventStore implements AutoCloseable {
    private final HikariDataSource pool;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;

    public QuoteEventStore(String url, String user, String password) {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(url);
        config.setUsername(user);
        config.setPassword(password);
        config.setMaximumPoolSize(4);
        config.setMinimumIdle(0);
        config.setConnectionTimeout(3000);
        config.setConnectionInitSql("SET time_zone = '+00:00', innodb_lock_wait_timeout = 3");
        pool = new HikariDataSource(config);
        try {
            Flyway.configure()
                    .dataSource(pool)
                    .locations("classpath:db/quote-events")
                    .table("be_quote_schema_history")
                    .cleanDisabled(true)
                    .load()
                    .migrate();
        } catch (RuntimeException error) {
            pool.close();
            throw error;
        }
        jdbc = new JdbcTemplate(pool);
        jdbc.setQueryTimeout(3);
        transaction = new TransactionTemplate(new DataSourceTransactionManager(pool));
        transaction.setTimeout(10);
    }

    public ProcessingResult apply(EventRecord record, DecodedEvent event) {
        return transaction.execute(status -> {
            QuoteEvent quote = event.quote();
            // The upsert also serializes concurrent first events before SELECT FOR UPDATE.
            jdbc.update(
                    "INSERT INTO be_quote_latest(dataset,symbol) VALUES (?,?) ON DUPLICATE KEY UPDATE symbol=VALUES(symbol)",
                    quote.dataset(),
                    quote.symbol());
            var latest = jdbc.queryForMap(
                    "SELECT order_key,source_event_id,payload FROM be_quote_latest WHERE dataset=? AND symbol=? FOR UPDATE",
                    quote.dataset(),
                    quote.symbol());
            var seen = jdbc.query(
                    "SELECT fingerprint,outcome FROM be_quote_seen WHERE event_id=?",
                    (rs, index) -> new Seen(rs.getString(1), rs.getString(2)),
                    quote.eventId());
            if (!seen.isEmpty()) {
                if (seen.getFirst().fingerprint().equals(event.fingerprint())) {
                    if (seen.getFirst().outcome().equals(ProcessingResult.QUARANTINED.name())) {
                        quarantineInside(record, "ORDER_KEY_COLLISION");
                        return ProcessingResult.QUARANTINED;
                    }
                    return ProcessingResult.DUPLICATE;
                }
                quarantineInside(record, "EVENT_ID_COLLISION");
                return ProcessingResult.QUARANTINED;
            }
            String previous = (String) latest.get("order_key");
            int compared = previous == null ? 1 : quote.orderKey().compareTo(previous);
            if (compared == 0) {
                if (!quote.sourceEventId().equals(latest.get("source_event_id"))
                        || !event.canonical().equals(latest.get("payload"))) {
                    // Reserve even a rejected ID: a modified retry must never become a new quote.
                    remember(event, ProcessingResult.QUARANTINED);
                    quarantineInside(record, "ORDER_KEY_COLLISION");
                    return ProcessingResult.QUARANTINED;
                }
                remember(event, ProcessingResult.DUPLICATE);
                return ProcessingResult.DUPLICATE;
            }
            ProcessingResult outcome = compared < 0 ? ProcessingResult.STALE : ProcessingResult.APPLIED;
            remember(event, outcome);
            if (outcome == ProcessingResult.APPLIED) {
                jdbc.update(
                        "UPDATE be_quote_latest SET order_key=?,source_event_id=?,payload=?,updated_at=CURRENT_TIMESTAMP(6) WHERE dataset=? AND symbol=?",
                        quote.orderKey(),
                        quote.sourceEventId(),
                        event.canonical(),
                        quote.dataset(),
                        quote.symbol());
                jdbc.update(
                        "INSERT INTO be_quote_delivery_outbox(event_id,dataset,symbol,payload) VALUES (?,?,?,?)",
                        quote.eventId(),
                        quote.dataset(),
                        quote.symbol(),
                        event.canonical());
            }
            return outcome;
        });
    }

    private record Seen(String fingerprint, String outcome) {}

    private void remember(DecodedEvent event, ProcessingResult outcome) {
        jdbc.update(
                "INSERT INTO be_quote_seen(event_id,fingerprint,outcome) VALUES (?,?,?)",
                event.quote().eventId(),
                event.fingerprint(),
                outcome.name());
    }

    public void quarantine(EventRecord record, String reason) {
        transaction.executeWithoutResult(status -> quarantineInside(record, reason));
    }

    private void quarantineInside(EventRecord record, String reason) {
        byte[] value = record.value();
        jdbc.update(
                "INSERT INTO be_quote_quarantine(topic,partition_id,record_offset,reason,key_bytes,value_bytes,value_sha256,original_size) VALUES (?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE last_seen_at=CURRENT_TIMESTAMP(6)",
                record.topic(),
                record.partition(),
                record.offset(),
                reason,
                limited(record.key(), 256),
                limited(value, 65536),
                QuoteEventDecoder.sha256(value == null ? new byte[0] : value),
                value == null ? -1 : value.length);
    }

    private static byte[] limited(byte[] bytes, int max) {
        return bytes == null ? null : Arrays.copyOf(bytes, Math.min(bytes.length, max));
    }

    /** Latest committed event observed by this consumer; DATA's snapshot can still be newer. */
    public Optional<QuoteEvent> latest(String dataset, String symbol) {
        return jdbc
                .query(
                        "SELECT payload FROM be_quote_latest WHERE dataset=? AND symbol=? AND payload IS NOT NULL",
                        (rs, index) -> decode(dataset, symbol, rs.getString(1)),
                        dataset,
                        symbol)
                .stream()
                .findFirst();
    }

    public record PendingChange(long id, String eventId, String dataset, String symbol, String payload) {}
    /** No id > cursor API: concurrent transactions can commit auto-increment IDs out of order. */
    public List<PendingChange> pendingChanges(int limit) {
        if (limit < 1 || limit > 1000) {
            throw new IllegalArgumentException("Limit must be 1..1000");
        }
        return jdbc.query(
                "SELECT id,event_id,dataset,symbol,payload FROM be_quote_delivery_outbox WHERE delivered_at IS NULL ORDER BY id LIMIT ?",
                (rs, index) -> new PendingChange(
                        rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5)),
                limit);
    }

    public DispatcherLock acquireDispatcherLock() {
        Connection connection = null;
        try {
            connection = pool.getConnection();
            try (var statement = connection.createStatement()) {
                statement.setQueryTimeout(3);
                try (var rows = statement.executeQuery(
                        "SELECT GET_LOCK(SHA2(CONCAT('imhear-quote-sse:', DATABASE()),256),0)")) {
                    if (!rows.next() || rows.getInt(1) != 1) throw new SQLException("SSE dispatcher already active");
                }
            }
            return new DispatcherLock(connection);
        } catch (SQLException error) {
            if (connection != null)
                try {
                    connection.close();
                } catch (SQLException closeError) {
                    error.addSuppressed(closeError);
                }
            throw new IllegalStateException("Cannot acquire SSE dispatcher lock", error);
        }
    }

    public static final class DispatcherLock implements AutoCloseable {
        private final Connection connection;
        private boolean closed;

        private DispatcherLock(Connection connection) {
            this.connection = connection;
        }

        public synchronized void verify() {
            if (closed) throw new IllegalStateException("Dispatcher lock closed");
            try (var statement = connection.createStatement()) {
                statement.setQueryTimeout(3);
                try (var rows = statement.executeQuery(
                        "SELECT IS_USED_LOCK(SHA2(CONCAT('imhear-quote-sse:', DATABASE()),256)) = CONNECTION_ID()")) {
                    if (!rows.next() || rows.getInt(1) != 1) throw new SQLException("Dispatcher lock lost");
                }
            } catch (SQLException error) {
                throw new IllegalStateException("Dispatcher lock unavailable", error);
            }
        }

        /** Fence the acknowledgement on the lock-owning session, including transparent reconnects. */
        public synchronized void acknowledgeDelivery(long id) {
            if (closed) throw new IllegalStateException("Dispatcher lock closed");
            try (var statement = connection.prepareStatement(
                    "UPDATE be_quote_delivery_outbox SET delivered_at=COALESCE(delivered_at,CURRENT_TIMESTAMP(6)) WHERE id=? AND IS_USED_LOCK(SHA2(CONCAT('imhear-quote-sse:', DATABASE()),256)) = CONNECTION_ID()")) {
                statement.setQueryTimeout(3);
                statement.setLong(1, id);
                if (statement.executeUpdate() != 1)
                    throw new SQLException("Delivery acknowledgement fenced or missing");
            } catch (SQLException error) {
                throw new IllegalStateException("Delivery acknowledgement unavailable", error);
            }
        }

        @Override
        public synchronized void close() {
            if (closed) return;
            closed = true;
            try {
                try (var statement = connection.createStatement()) {
                    statement.setQueryTimeout(3);
                    statement.execute("SELECT RELEASE_LOCK(SHA2(CONCAT('imhear-quote-sse:', DATABASE()),256))");
                }
            } catch (SQLException ignored) {
                try {
                    connection.abort(Runnable::run);
                } catch (SQLException abortError) {
                    ignored.addSuppressed(abortError);
                }
            } finally {
                try {
                    connection.close();
                } catch (SQLException ignored) {
                    /* pool shutdown also closes it */
                }
            }
        }
    }

    private QuoteEvent decode(String dataset, String symbol, String json) {
        return new QuoteEventDecoder(dataset)
                .decode(new EventRecord(
                        "imhear." + dataset + ".derived.v1",
                        0,
                        0,
                        symbol.getBytes(StandardCharsets.UTF_8),
                        json.getBytes(StandardCharsets.UTF_8)))
                .quote();
    }

    @Override
    public void close() {
        pool.close();
    }
}
