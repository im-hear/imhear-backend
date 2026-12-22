package com.imhear.backend.domain.notification.repository;

import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@ConditionalOnProperty(name = "member.enabled", havingValue = "true")
public class PushStore {
    private final JdbcTemplate db;

    public PushStore(@Qualifier("memberDataSource") DataSource source) {
        db = new JdbcTemplate(source);
    }

    public boolean active(String owner, String endpoint) {
        return !db.queryForList(
                        "SELECT 1 FROM notification_devices WHERE member_id=? AND endpoint_hash=SHA2(?,256)",
                        Integer.class,
                        owner,
                        endpoint)
                .isEmpty();
    }

    @Transactional("memberTransactionManager")
    public boolean register(String owner, String endpoint) {
        db.queryForObject("SELECT id FROM members WHERE id=? FOR UPDATE", String.class, owner);
        if (active(owner, endpoint)) return true;
        if (db.queryForObject("SELECT COUNT(*) FROM notification_devices WHERE member_id=?", Integer.class, owner)
                >= 10) return false;
        db.update("DELETE FROM notification_devices WHERE endpoint_hash=SHA2(?,256)", endpoint);
        db.update(
                "INSERT INTO notification_devices VALUES(SHA2(?,256),?,?,UTC_TIMESTAMP(6),?)",
                endpoint,
                endpoint,
                owner,
                UUID.randomUUID().toString());
        return true;
    }

    public void remove(String owner, String endpoint) {
        db.update("DELETE FROM notification_devices WHERE member_id=? AND endpoint_hash=SHA2(?,256)", owner, endpoint);
    }

    public record Task(String registration, String notification, String endpoint) {
        @Override
        public String toString() {
            return "PushTask[redacted]";
        }
    }

    public List<Task> pending() {
        return db.query(
                """
        SELECT d.registration_id,n.id,d.endpoint FROM notification_devices d
        JOIN notifications n ON n.member_id=d.member_id AND n.inserted_at>d.registered_at
        LEFT JOIN notification_deliveries a ON d.registration_id=a.registration_id AND n.id=a.notification_id
        WHERE a.notification_id IS NULL AND NOT n.is_read AND n.inserted_at>=UTC_TIMESTAMP(6)-INTERVAL 10 MINUTE
        ORDER BY n.inserted_at LIMIT 20
        """,
                (rs, n) -> new Task(rs.getString(1), rs.getString(2), rs.getString(3)));
    }

    public boolean claim(Task task) {
        try {
            return db.update(
                            """
            INSERT INTO notification_deliveries
            SELECT d.registration_id,n.id,UTC_TIMESTAMP(6) FROM notification_devices d
            JOIN notifications n ON d.member_id=n.member_id AND n.inserted_at>d.registered_at
            WHERE d.registration_id=? AND n.id=? AND NOT n.is_read
            """,
                            task.registration(),
                            task.notification())
                    == 1;
        } catch (org.springframework.dao.DuplicateKeyException duplicate) {
            return false;
        }
    }

    public void expire(Task task) {
        db.update("DELETE FROM notification_devices WHERE registration_id=?", task.registration());
    }
}
