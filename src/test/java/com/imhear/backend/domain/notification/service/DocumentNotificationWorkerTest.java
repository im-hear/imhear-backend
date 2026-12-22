package com.imhear.backend.domain.notification.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.imhear.backend.domain.notification.service.DocumentNotificationWorker.Entry;
import com.imhear.backend.domain.notification.service.DocumentNotificationWorker.Feed;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class DocumentNotificationWorkerTest {
    private static final Instant NOW = Instant.parse("2026-12-22T01:34:56Z");

    @Test
    void onlyCompanyHeadlinesNotSearchHits() {
        String id = "a".repeat(64);
        assertTrue(DocumentNotificationWorker.eligible(Feed.NEWS, "000660", new Entry(id, "SK 하이닉스, 증설", NOW)));
        assertTrue(DocumentNotificationWorker.eligible(Feed.NEWS, "035420", new Entry(id, "ＮＡＶＥＲ 실적", NOW)));
        assertFalse(DocumentNotificationWorker.eligible(Feed.NEWS, "035420", new Entry(id, "문의 news@naver.com", NOW)));
        assertFalse(
                DocumentNotificationWorker.eligible(Feed.NEWS, "035420", new Entry(id, "소식 https://naver.com/", NOW)));
        assertFalse(DocumentNotificationWorker.eligible(Feed.NEWS, "005930", new Entry(id, "다른 회사 소식", NOW)));
        assertFalse(DocumentNotificationWorker.eligible(Feed.NEWS, "005930", new Entry(id, "삼성전자\n위조", NOW)));
        assertFalse(DocumentNotificationWorker.eligible(Feed.DISCLOSURE, "005930", new Entry(id, "보고서", NOW)));
    }

    @Test
    void emptySubscriptionsSkipPostgres() {
        var pg = mock(JdbcTemplate.class);
        new DocumentNotificationWorker(mock(JdbcTemplate.class), pg).poll();
        verifyNoInteractions(pg);
    }

    @Test
    void newsFailureDoesNotSuppressDateOnlyDartAndDeliveryRechecksSubscription() {
        var pg = mock(JdbcTemplate.class);
        var db = mock(JdbcTemplate.class);
        when(db.queryForList(contains("news_alerts"), eq(String.class)))
                .thenThrow(new DataAccessResourceFailureException("offline"));
        when(db.queryForList(contains("disclosure_alerts"), eq(String.class)))
                .thenReturn(List.of("005930", "005930,999999"));
        when(pg.query(
                        eq(Feed.DISCLOSURE.sql),
                        ArgumentMatchers.<RowMapper<Entry>>any(),
                        eq("005930"),
                        any(OffsetDateTime.class)))
                .thenReturn(List.of(new Entry("20261222000001", "기업설명회 개최", NOW)));
        new DocumentNotificationWorker(db, pg).poll();
        verify(db)
                .update(
                        contains("disclosure_alerts=TRUE AND FIND_IN_SET(?,watched)>0 AND watch_since <= ?"),
                        eq("DISCLOSURE"),
                        eq("005930"),
                        eq("기업설명회 개최"),
                        eq("DISCLOSURE:005930:20261222000001"),
                        eq("005930"),
                        eq(LocalDateTime.parse("2026-12-22T01:34:56")));
    }
}
