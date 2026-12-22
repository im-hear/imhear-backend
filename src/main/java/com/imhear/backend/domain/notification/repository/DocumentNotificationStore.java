package com.imhear.backend.domain.notification.repository;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(
        name = {"member.enabled", "documents.store.enabled"},
        havingValue = "true")
public class DocumentNotificationStore {
    private final JdbcTemplate members;
    private final JdbcTemplate documents;

    @Autowired
    public DocumentNotificationStore(
            @Qualifier("memberDataSource") DataSource memberSource,
            @Qualifier("documentsDataSource") DataSource documentSource) {
        this(new JdbcTemplate(memberSource), new JdbcTemplate(documentSource));
        documents.setQueryTimeout(3);
        members.setQueryTimeout(3);
    }

    public DocumentNotificationStore(JdbcTemplate members, JdbcTemplate documents) {
        this.members = members;
        this.documents = documents;
    }

    public enum Feed {
        NEWS(
                "news_alerts",
                "[0-9a-f]{64}",
                """
            SELECT d.document_id, d.payload->>'title', least(d.first_collected_at, d.published_at), d.first_collected_at
            FROM naver_news_documents d
            WHERE EXISTS (SELECT 1 FROM naver_news_symbols s WHERE s.document_id=d.document_id AND s.symbol=?)
              AND d.published_at BETWEEN now()-interval '24 hours' AND now()
              AND (d.first_collected_at,d.document_id) > (?,?) AND d.first_collected_at <= ?
            ORDER BY d.first_collected_at,d.document_id LIMIT ?
            """),
        DISCLOSURE(
                "disclosure_alerts",
                "[0-9]{14}",
                """
            SELECT receipt_no,title,first_collected_at,first_collected_at
            FROM dart_disclosures WHERE stock_code=?
              AND receipt_date BETWEEN (now() AT TIME ZONE 'Asia/Seoul')::date-1 AND (now() AT TIME ZONE 'Asia/Seoul')::date
              AND (first_collected_at,receipt_no) > (?,?) AND first_collected_at <= ?
              AND receipt_date=(first_collected_at AT TIME ZONE 'Asia/Seoul')::date
            ORDER BY first_collected_at,receipt_no LIMIT ?
            """);
        final String flag;
        private final String idPattern;

        public boolean validId(String id) {
            return id != null && id.matches(idPattern);
        }

        final String sql;

        Feed(String flag, String idPattern, String sql) {
            this.flag = flag;
            this.idPattern = idPattern;
            this.sql = sql;
        }
    }

    public record Entry(String id, String title, Instant eligibleAt, Instant collectedAt) {}

    public static final int PAGE_SIZE = 100;

    public List<String> watched(Feed feed) {
        return members.queryForList(
                "SELECT DISTINCT watched FROM notification_settings WHERE " + feed.flag + "=TRUE AND watched<>''",
                String.class);
    }

    public List<Entry> page(Feed feed, String symbol, Instant after, String lastId, Instant until) {
        return documents.query(
                feed.sql,
                (rs, row) -> new Entry(
                        rs.getString(1),
                        rs.getString(2),
                        rs.getTimestamp(3).toInstant(),
                        rs.getTimestamp(4).toInstant()),
                symbol,
                after.atOffset(ZoneOffset.UTC),
                lastId,
                until.atOffset(ZoneOffset.UTC),
                PAGE_SIZE);
    }

    public void deliver(Feed feed, String symbol, Entry entry, String title) {
        // Recheck opt-in and watch start in the write statement so a concurrent unsubscribe wins.
        members.update(
                """
             INSERT INTO notifications(id,member_id,kind,symbol,message,created_at,event_key)
             SELECT UUID(),member_id,?,?,?,UTC_TIMESTAMP(6),?
             FROM notification_settings
             WHERE %s=TRUE AND FIND_IN_SET(?,watched)>0 AND watch_since <= ?
             ON DUPLICATE KEY UPDATE id=id
             """
                        .formatted(feed.flag),
                feed.name(),
                symbol,
                title,
                feed.name() + ":" + symbol + ":" + entry.id(),
                symbol,
                LocalDateTime.ofInstant(entry.eligibleAt(), ZoneOffset.UTC));
    }
}
