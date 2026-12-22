package com.imhear.backend.domain.notification.service;

import java.text.Normalizer;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(
        name = {"member.enabled", "documents.store.enabled"},
        havingValue = "true")
public class DocumentNotificationWorker {
    private static final Logger log = LoggerFactory.getLogger(DocumentNotificationWorker.class);
    private static final Map<String, List<String>> names = Map.of(
            "005930", List.of("삼성전자", "삼전"),
            "000660", List.of("sk하이닉스", "하이닉스"),
            "035420", List.of("네이버", "naver"),
            "005380", List.of("현대자동차", "현대차"),
            "035720", List.of("카카오"),
            "373220", List.of("lg에너지솔루션", "lg엔솔"));
    private static final Pattern URL = Pattern.compile("(?:https?://|www\\.)\\S+|\\bnaver\\.com\\b");
    private final JdbcTemplate members;
    private final JdbcTemplate documents;

    @Autowired
    public DocumentNotificationWorker(
            @Qualifier("memberDataSource") DataSource memberSource,
            @Qualifier("documentsDataSource") DataSource documentSource) {
        this(new JdbcTemplate(memberSource), new JdbcTemplate(documentSource));
        documents.setQueryTimeout(3);
        members.setQueryTimeout(3);
    }

    DocumentNotificationWorker(JdbcTemplate members, JdbcTemplate documents) {
        this.members = members;
        this.documents = documents;
    }

    enum Feed {
        NEWS(
                "news_alerts",
                "[0-9a-f]{64}",
                """
            SELECT d.document_id, d.payload->>'title', least(d.first_collected_at, d.published_at)
            FROM naver_news_documents d
            WHERE EXISTS (SELECT 1 FROM naver_news_symbols s WHERE s.document_id=d.document_id AND s.symbol=?)
              AND d.published_at BETWEEN now()-interval '24 hours' AND now()
              AND d.first_collected_at BETWEEN ? AND now()
            ORDER BY d.first_collected_at DESC,d.document_id DESC LIMIT 100
            """),
        DISCLOSURE(
                "disclosure_alerts",
                "[0-9]{14}",
                """
            SELECT receipt_no,title,first_collected_at
            FROM dart_disclosures WHERE stock_code=?
              AND receipt_date BETWEEN (now() AT TIME ZONE 'Asia/Seoul')::date-1 AND (now() AT TIME ZONE 'Asia/Seoul')::date
              AND first_collected_at BETWEEN ? AND now()
              AND receipt_date=(first_collected_at AT TIME ZONE 'Asia/Seoul')::date
            ORDER BY first_collected_at DESC,receipt_no DESC LIMIT 100
            """);
        final String flag;
        final String idPattern;
        final String sql;

        Feed(String flag, String idPattern, String sql) {
            this.flag = flag;
            this.idPattern = idPattern;
            this.sql = sql;
        }
    }

    record Entry(String id, String title, Instant eligibleAt) {}

    // Overlap scans to tolerate late commits. The unique member/event key makes retries safe.
    private final Map<Feed, Instant> checkpoints = new java.util.EnumMap<>(Feed.class);

    @Scheduled(initialDelay = 15000, fixedDelay = 30000)
    public void poll() {
        for (Feed feed : Feed.values()) {
            try {
                Instant now = Instant.now();
                var watched = members.queryForList(
                        "SELECT DISTINCT watched FROM notification_settings WHERE " + feed.flag
                                + "=TRUE AND watched<>''",
                        String.class);
                Instant from = checkpoints.getOrDefault(feed, now.minusSeconds(86400));
                var symbols = watched.stream()
                        .flatMap(w -> Arrays.stream(w.split(",")))
                        .filter(names::containsKey)
                        .distinct()
                        .toList();
                for (String symbol : symbols) {
                    var entries = documents.query(
                            feed.sql,
                            (rs, row) -> new Entry(
                                    rs.getString(1),
                                    rs.getString(2),
                                    rs.getTimestamp(3).toInstant()),
                            symbol,
                            from.atOffset(ZoneOffset.UTC));
                    for (Entry entry : entries) {
                        if (eligible(feed, symbol, entry)) dispatch(feed, symbol, entry);
                    }
                }
                checkpoints.put(feed, now.minusSeconds(120));
            } catch (DataAccessException ex) {
                log.warn(
                        "Document alert scan failed feed={} type={}",
                        feed,
                        ex.getClass().getSimpleName());
            }
        }
    }

    static boolean eligible(Feed feed, String symbol, Entry entry) {
        if (entry.id() == null
                || !entry.id().matches(feed.idPattern)
                || entry.title() == null
                || entry.title().isBlank()
                || entry.title()
                        .codePoints()
                        .anyMatch(c -> Character.isISOControl(c) || Character.getType(c) == Character.FORMAT))
            return false;
        if (feed == Feed.DISCLOSURE) return true;
        String normalized =
                Normalizer.normalize(entry.title(), Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        String headline = URL.matcher(normalized).replaceAll("").replaceAll("\\s+", "");
        return names.getOrDefault(symbol, List.of()).stream().anyMatch(headline::contains);
    }

    private void dispatch(Feed feed, String symbol, Entry entry) {
        String title = entry.title().strip();
        if (title.codePointCount(0, title.length()) > 180)
            title = title.substring(0, title.offsetByCodePoints(0, 179)) + "…";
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
