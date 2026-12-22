package com.imhear.backend.domain.notification.service;

import com.imhear.backend.domain.notification.repository.DocumentNotificationStore;
import com.imhear.backend.domain.notification.repository.DocumentNotificationStore.Entry;
import com.imhear.backend.domain.notification.repository.DocumentNotificationStore.Feed;
import java.text.Normalizer;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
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
    private final DocumentNotificationStore store;

    public DocumentNotificationWorker(DocumentNotificationStore store) {
        this.store = store;
    }
    // Overlap scans to tolerate late commits. The unique member/event key makes retries safe.
    private final Map<Feed, Instant> checkpoints = new java.util.EnumMap<>(Feed.class);

    @Scheduled(initialDelay = 15000, fixedDelay = 30000)
    public void poll() {
        for (Feed feed : Feed.values()) {
            try {
                Instant now = Instant.now();
                var watched = store.watched(feed);
                Instant from = checkpoints.getOrDefault(feed, now.minusSeconds(86400));
                var symbols = watched.stream()
                        .flatMap(w -> Arrays.stream(w.split(",")))
                        .filter(names::containsKey)
                        .distinct()
                        .toList();
                for (String symbol : symbols) {
                    Instant after = from;
                    String lastId = "";
                    while (true) {
                        var entries = store.page(feed, symbol, after, lastId, now);
                        for (Entry entry : entries) {
                            if (eligible(feed, symbol, entry)) dispatch(feed, symbol, entry);
                        }
                        if (entries.size() < DocumentNotificationStore.PAGE_SIZE) break;
                        Entry last = entries.getLast();
                        after = last.collectedAt();
                        lastId = last.id();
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
        if (!feed.validId(entry.id())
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
        store.deliver(feed, symbol, entry, title);
    }
}
