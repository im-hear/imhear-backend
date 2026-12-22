package com.imhear.backend.domain.notification.repository;

import com.imhear.backend.domain.notification.dto.Inbox;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@ConditionalOnProperty(name = "member.enabled", havingValue = "true")
@Transactional("memberTransactionManager")
public class NotificationStore {
    private final JdbcTemplate jdbc;

    private final JdbcTemplate documents;

    public NotificationStore(
            @Qualifier("memberDataSource") DataSource source,
            @Qualifier("documentsDataSource") Optional<DataSource> docs) {
        this.documents = docs.map(JdbcTemplate::new).orElse(null);
        if (documents != null) documents.setQueryTimeout(2);
        jdbc = new JdbcTemplate(source);
    }

    private Map<String, String> resolve(List<String> keys) {
        if (documents == null) return Map.of();
        var ids = keys.stream()
                .filter(k -> k.matches("NEWS:[0-9]{6}:[0-9a-f]{64}"))
                .map(k -> k.substring(12))
                .distinct()
                .toList();
        if (ids.isEmpty()) return Map.of();
        Map<String, String> urls = new HashMap<>();
        try {
            new org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate(documents)
                    .query(
                            "SELECT document_id,original_url FROM naver_news_documents WHERE document_id IN (:ids)",
                            Map.of("ids", ids),
                            rs -> {
                                String url = rs.getString(2);
                                if (validLink(url)) urls.put(rs.getString(1), url);
                            });
        } catch (org.springframework.dao.DataAccessException unavailable) {
            return Map.of();
        }
        Map<String, String> result = new HashMap<>();
        for (String key : keys) {
            var url = urls.get(key.substring(12));
            if (url != null) result.put(key, url);
        }
        return result;
    }

    static boolean validLink(String value) {
        if (value == null || value.length() > 2048) return false;
        try {
            var uri = java.net.URI.create(value);
            return uri.getHost() != null
                    && uri.getUserInfo() == null
                    && ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()));
        } catch (IllegalArgumentException badLink) {
            return false;
        }
    }

    public Inbox get(String owner) {
        record Row(
                String id,
                String kind,
                String symbol,
                String message,
                Instant createdAt,
                boolean read,
                String eventKey) {}
        var rows = jdbc.query(
                "SELECT id,kind,symbol,message,created_at,is_read,event_key FROM notifications WHERE member_id=? ORDER BY created_at DESC,id DESC LIMIT 100",
                (rs, n) -> new Row(
                        rs.getString(1),
                        rs.getString(2),
                        rs.getString(3),
                        rs.getString(4),
                        rs.getTimestamp(5).toInstant(),
                        rs.getBoolean(6),
                        rs.getString(7)),
                owner);
        var urls = resolve(rows.stream()
                .filter(r -> "NEWS".equals(r.kind())
                        && r.eventKey() != null
                        && r.eventKey().startsWith("NEWS:" + r.symbol() + ":"))
                .map(Row::eventKey)
                .toList());
        var items = rows.stream()
                .map(r -> new Inbox.Item(
                        r.id(), r.kind(), r.symbol(), r.message(), r.createdAt(), r.read(), urls.get(r.eventKey())))
                .toList();
        var unread = jdbc.queryForObject(
                "SELECT COUNT(*) FROM notifications WHERE member_id=? AND is_read=FALSE", Long.class, owner);
        var rules = rules(owner);
        var options = jdbc.query(
                "SELECT trade_alerts,news_alerts,disclosure_alerts,watched FROM notification_settings WHERE member_id=?",
                (rs, n) -> new Inbox.Settings(
                        rs.getBoolean(1),
                        rs.getBoolean(2),
                        rs.getBoolean(3),
                        rs.getString(4).isEmpty()
                                ? List.of()
                                : List.of(rs.getString(4).split(","))),
                owner);
        var s = options.isEmpty() ? new Inbox.Settings(true, false, false, List.of()) : options.getFirst();
        return new Inbox(unread, items, rules, s.tradeAlerts(), s.newsAlerts(), s.disclosureAlerts(), s.watched());
    }

    private List<Inbox.Rule> rules(String owner) {
        return jdbc.query(
                "SELECT id,symbol,direction,target FROM notification_rules WHERE member_id=? ORDER BY symbol,direction,target",
                (rs, n) -> new Inbox.Rule(rs.getString(1), rs.getString(2), rs.getString(3), rs.getLong(4)),
                owner);
    }

    public enum Creation {
        CREATED,
        LIMIT,
        DUPLICATE
    }

    public Creation add(String owner, Inbox.NewRule input) {
        jdbc.queryForObject("SELECT id FROM members WHERE id=? FOR UPDATE", String.class, owner);
        var active = rules(owner);
        if (active.stream()
                .anyMatch(r -> r.symbol().equals(input.symbol())
                        && r.direction().equals(input.direction())
                        && r.target() == input.target())) return Creation.DUPLICATE;
        if (active.size() >= 20) return Creation.LIMIT;
        jdbc.update(
                "INSERT INTO notification_rules(id,member_id,symbol,direction,target) VALUES(?,?,?,?,?)",
                UUID.randomUUID().toString(),
                owner,
                input.symbol(),
                input.direction(),
                input.target());
        return Creation.CREATED;
    }

    public void delete(String owner, String id) {
        jdbc.update("DELETE FROM notification_rules WHERE member_id=? AND id=?", owner, id);
    }

    public void read(String owner, String id) {
        if (id == null) jdbc.update("UPDATE notifications SET is_read=TRUE WHERE member_id=? AND is_read=FALSE", owner);
        else jdbc.update("UPDATE notifications SET is_read=TRUE WHERE member_id=? AND id=?", owner, id);
    }

    public void update(String owner, Inbox.Settings s) {
        String watched = String.join(",", s.watched().stream().sorted().toList());
        jdbc.update(
                """
        INSERT INTO notification_settings(member_id,trade_alerts,news_alerts,disclosure_alerts,watched,watch_since)
        VALUES(?,?,?,?,?,UTC_TIMESTAMP(6))
        ON DUPLICATE KEY UPDATE watch_since=IF(news_alerts<>? OR disclosure_alerts<>? OR watched<>?,UTC_TIMESTAMP(6),watch_since),
        trade_alerts=?,news_alerts=?,disclosure_alerts=?,watched=?
        """,
                owner,
                s.tradeAlerts(),
                s.newsAlerts(),
                s.disclosureAlerts(),
                watched,
                s.newsAlerts(),
                s.disclosureAlerts(),
                watched,
                s.tradeAlerts(),
                s.newsAlerts(),
                s.disclosureAlerts(),
                watched);
    }

    public List<String> symbols() {
        return jdbc.queryForList("SELECT DISTINCT symbol FROM notification_rules", String.class);
    }

    public void trigger(String symbol, long price, Instant at) {
        var matches = jdbc.query(
                """
        SELECT id,member_id,direction,target FROM notification_rules WHERE symbol=?
        AND ((direction='ABOVE' AND target<=?) OR (direction='BELOW' AND target>=?))
        ORDER BY id LIMIT 100 FOR UPDATE SKIP LOCKED
        """,
                (rs, n) -> new Match(rs.getString(1), rs.getString(2), rs.getString(3), rs.getLong(4)),
                symbol,
                price,
                price);
        for (var r : matches) {
            String message = String.format(
                    Locale.KOREA,
                    "목표가 %,d원 %s 도달 · 체결가 %,d원",
                    r.target(),
                    r.direction().equals("ABOVE") ? "이상" : "이하",
                    price);
            jdbc.update(
                    "INSERT INTO notifications(id,member_id,kind,symbol,message,created_at,event_key) VALUES(?,?,'PRICE',?,?,?,?)",
                    UUID.randomUUID().toString(),
                    r.owner(),
                    symbol,
                    message,
                    Timestamp.from(at),
                    "PRICE:" + r.id());
            delete(r.owner(), r.id());
        }
    }

    private record Match(String id, String owner, String direction, long target) {}

    private record OrderEvent(String id, String status) {}

    public void orders() {
        var events = jdbc.query(
                """
        SELECT draft_id,status FROM order_execution_outbox WHERE notification_done=FALSE AND status IN ('UNKNOWN','ACCEPTED','REJECTED')
        ORDER BY occurred_at LIMIT 100 FOR UPDATE SKIP LOCKED
        """,
                (rs, n) -> new OrderEvent(rs.getString(1), rs.getString(2)));
        for (var event : events) {
            jdbc.update(
                    """
            INSERT INTO notifications(id,member_id,kind,symbol,message,created_at,event_key)
            SELECT UUID(),d.member_id,'ORDER',d.symbol,
            CASE o.status WHEN 'ACCEPTED' THEN '모의주문이 접수됐어요. 체결 여부는 주문 내역에서 확인하세요.'
            WHEN 'REJECTED' THEN '모의주문이 거절됐어요.' ELSE '모의주문 결과를 확인하지 못했어요. 다시 주문하기 전에 주문 내역을 확인하세요.' END,
            o.occurred_at,CONCAT('ORDER:',o.draft_id,':',o.status)
            FROM order_execution_outbox o JOIN order_drafts d ON o.draft_id=d.draft_id
            LEFT JOIN notification_settings s ON s.member_id=d.member_id
            WHERE o.draft_id=? AND o.status=? AND COALESCE(s.trade_alerts,TRUE)
            """,
                    event.id(),
                    event.status());
            jdbc.update(
                    "UPDATE order_execution_outbox SET notification_done=TRUE WHERE draft_id=? AND status=?",
                    event.id(),
                    event.status());
        }
    }
}
