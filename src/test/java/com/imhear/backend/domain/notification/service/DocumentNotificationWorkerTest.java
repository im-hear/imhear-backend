package com.imhear.backend.domain.notification.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.imhear.backend.domain.notification.repository.DocumentNotificationStore;
import com.imhear.backend.domain.notification.repository.DocumentNotificationStore.Entry;
import com.imhear.backend.domain.notification.repository.DocumentNotificationStore.Feed;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

class DocumentNotificationWorkerTest {
    private static final Instant NOW = Instant.parse("2026-12-22T01:34:56Z");

    @Test
    void onlyCompanyHeadlinesNotSearchHits() {
        String id = "a".repeat(64);
        assertTrue(DocumentNotificationWorker.eligible(Feed.NEWS, "000660", new Entry(id, "SK 하이닉스, 증설", NOW, NOW)));
        assertTrue(DocumentNotificationWorker.eligible(Feed.NEWS, "035420", new Entry(id, "ＮＡＶＥＲ 실적", NOW, NOW)));
        assertFalse(
                DocumentNotificationWorker.eligible(Feed.NEWS, "035420", new Entry(id, "문의 news@naver.com", NOW, NOW)));
        assertFalse(DocumentNotificationWorker.eligible(
                Feed.NEWS, "035420", new Entry(id, "소식 https://naver.com/", NOW, NOW)));
        assertFalse(DocumentNotificationWorker.eligible(Feed.NEWS, "005930", new Entry(id, "다른 회사 소식", NOW, NOW)));
        assertFalse(DocumentNotificationWorker.eligible(Feed.NEWS, "005930", new Entry(id, "삼성전자\n위조", NOW, NOW)));
        assertFalse(DocumentNotificationWorker.eligible(Feed.DISCLOSURE, "005930", new Entry(id, "보고서", NOW, NOW)));
    }

    @Test
    void emptySubscriptionsSkipPostgres() {
        var store = mock(DocumentNotificationStore.class);
        new DocumentNotificationWorker(store).poll();
        verify(store, never()).page(any(), any(), any(), any(), any());
    }

    @Test
    void sameTimestampPagesDrainAndFailureKeepsPreviousWindow() {
        var store = mock(DocumentNotificationStore.class);
        when(store.watched(Feed.NEWS)).thenThrow(new DataAccessResourceFailureException("offline"));
        when(store.watched(Feed.DISCLOSURE)).thenReturn(List.of("005930", "005930,999999"));
        var first = java.util.stream.IntStream.rangeClosed(1, 100)
                .mapToObj(i -> new Entry(String.format("%014d", i), "a", NOW, NOW))
                .toList();
        var last = new Entry("00000000000101", "b", NOW, NOW);
        when(store.page(eq(Feed.DISCLOSURE), eq("005930"), any(), eq(""), any()))
                .thenReturn(first);
        when(store.page(
                        eq(Feed.DISCLOSURE),
                        eq("005930"),
                        eq(NOW),
                        eq(first.getLast().id()),
                        any()))
                .thenThrow(new DataAccessResourceFailureException("offline"))
                .thenReturn(List.of(last));
        var worker = new DocumentNotificationWorker(store);
        worker.poll();
        worker.poll();
        verify(store).deliver(Feed.DISCLOSURE, "005930", last, "b");
        verify(store, times(2)).deliver(Feed.DISCLOSURE, "005930", first.getFirst(), "a");
    }

    @Test
    void deliveryRechecksSubscriptionAndDeduplicatesByEvent() {
        var db = mock(org.springframework.jdbc.core.JdbcTemplate.class);
        var store = new DocumentNotificationStore(db, mock(org.springframework.jdbc.core.JdbcTemplate.class));
        var entry = new Entry("20261222000001", "report", NOW, NOW);
        store.deliver(Feed.DISCLOSURE, "005930", entry, "report");
        verify(db)
                .update(
                        contains("disclosure_alerts=TRUE AND FIND_IN_SET(?,watched)>0 AND watch_since <= ?"),
                        eq("DISCLOSURE"),
                        eq("005930"),
                        eq("report"),
                        eq("DISCLOSURE:005930:20261222000001"),
                        eq("005930"),
                        eq(java.time.LocalDateTime.parse("2026-12-22T01:34:56")));
    }
}
